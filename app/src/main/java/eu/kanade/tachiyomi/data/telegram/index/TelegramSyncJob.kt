package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.data.telegram.TelegramLog
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.telegram.TelegramPreferences
import eu.kanade.tachiyomi.data.telegram.saved.TelegramSavedWorkManager
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramAuthManager
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramAuthState
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

/**
 * Synchronisation quotidienne des canaux Telegram suivis, chaque jour à midi ([DAILY_HOUR]), plus
 * des relances rapprochées tant qu'un canal ajouté n'est pas lu jusqu'au bout. Les synchros
 * manuelles (toutes, un canal, une œuvre) passent par l'écran, pas par cette tâche.
 *
 * Seuls les index locaux sont mis à jour : aucun fichier n'est téléchargé.
 * Les nouveaux fichiers déclenchent une notification qui ouvre l'onglet
 * Explorer « Telegram ».
 */
class TelegramSyncJob(
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    /** Début du passage au premier plan en cours, 0 hors premier plan. */
    private var foregroundStart = 0L

    override suspend fun doWork(): Result = try {
        runSync().also {
            // Le passage de midi programme celui du lendemain ; les autres vérifient qu'il existe.
            if (DAILY_TAG in tags) scheduleNextDaily(applicationContext) else ensureDaily(applicationContext)
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        // Arrêt par le système (y compris la limite de 6 h d'Android 15) : le temps passé compte quand même.
        if (foregroundStart > 0L) {
            val preferences: TelegramPreferences = Injekt.get()
            preferences.foregroundUsedMs += System.currentTimeMillis() - foregroundStart
        }
        TelegramLog.w(
            "job",
            "ANNULÉ par le système: stopReason=${runCatching { stopReason }.getOrNull()} tentative=$runAttemptCount " +
                "(contraintes batterie/réseau ou remplacement de la tâche planifiée)",
        )
        throw e
    }

    private suspend fun runSync(): Result {
        val preferences: TelegramPreferences = Injekt.get()
        TelegramLog.i(
            "job",
            "DÉBUT tentative=$runAttemptCount autoSync=${preferences.autoSyncEnabled} " +
                "notifications=${preferences.notificationsEnabled} canaux=${preferences.allChatIds.size}",
        )
        if (!preferences.autoSyncEnabled) {
            TelegramLog.i("job", "rien à faire (synchro automatique coupée)")
            return Result.success()
        }

        val authManager: TelegramAuthManager = Injekt.get()
        if (!awaitReady(authManager)) {
            TelegramLog.w("job", "TDLib pas prêt (état=${authManager.authState.value::class.java.simpleName}), passage ignoré")
            return Result.success()
        }

        val manager: TelegramIndexManager = Injekt.get()
        // Android 15 coupe une appli qui dépasse 6 h de tâche « synchro » au premier plan sur 24 h.
        // On tient le compte et on s'arrête bien avant : la suite attend que la fenêtre se libère.
        val now = System.currentTimeMillis()
        if (now - preferences.foregroundWindowStart > DAY_MS) {
            preferences.foregroundWindowStart = now
            preferences.foregroundUsedMs = 0L
        }
        val foregroundLeft = FOREGROUND_DAILY_MS - preferences.foregroundUsedMs
        if (foregroundLeft < MIN_FOREGROUND_MS) {
            TelegramLog.w(
                "job",
                "lecture de fond déjà ${preferences.foregroundUsedMs / 60_000} min sur 24 h : pause jusqu'à la libération de la fenêtre",
            )
            return Result.success()
        }
        run {
            foregroundStart = System.currentTimeMillis()
            // Lecture longue : au premier plan, avec une notification, pour que le système ne
            // l'arrête pas au bout de quelques secondes.
            setForegroundSafely()
            val progress = CoroutineScope(currentCoroutineContext()).launch {
                manager.syncState.collect { showProgress(it) }
            }
            // Deux passes séparées, animés et mangas, chacune avec sa synchro et sa reconnaissance.
            // L'ordre alterne d'un passage à l'autre : une passe interrompue ne bloque pas l'autre.
            val documentsFirst = preferences.crawlDocumentsFirst
            preferences.crawlDocumentsFirst = !documentsFirst
            val kinds = if (documentsFirst) {
                listOf(TelegramMediaKind.DOCUMENT, TelegramMediaKind.VIDEO)
            } else {
                listOf(TelegramMediaKind.VIDEO, TelegramMediaKind.DOCUMENT)
            }
            TelegramLog.i("job", "ordre des passes: $kinds")
            val scanned = mutableSetOf<Long>()
            var recognitionUnfinished = false
            // Plafond global : Android coupe une tâche « synchro » au premier plan après 6 h et fait
            // planter l'appli. On rend la main bien avant ; la suite reprend au passage suivant.
            val finished = kotlinx.coroutines.withTimeoutOrNull(minOf(JOB_BUDGET_MS, foregroundLeft)) {
            for (kind in kinds) {
                val summaries = runCatching { manager.syncAll(kind = kind, skip = scanned) }
                    .onFailure {
                        currentCoroutineContext().ensureActive()
                        TelegramLog.e("job", "syncAll($kind) a échoué: ${it::class.java.simpleName}: ${it.message}", it)
                    }
                    .getOrNull() ?: continue
                scanned += preferences.enabledChatsFor(kind)

                if (preferences.notificationsEnabled) {
                    TelegramSyncNotifier(applicationContext).notify(summaries)
                }

                // Reconnaissance des œuvres inconnues (AniList, Kitsu, TVmaze, Wikipédia).
                // Durée bornée : le système tue un worker trop long, le reste reprend
                // au prochain passage grâce au cache.
                // Tant qu'un canal reste à lire, la lecture passe d'abord : la reconnaissance est courte.
                val budget = if (manager.hasIncompleteChannels(kind)) RECOGNIZE_WHILE_CRAWLING_MS else RECOGNIZE_BUDGET_MS
                runCatching {
                    val done = kotlinx.coroutines.withTimeoutOrNull(budget) { manager.recognizeAll(kind) }
                    if (done == null) {
                        recognitionUnfinished = true
                        TelegramLog.w("job", "reconnaissance $kind interrompue après ${budget / 60_000} min (reprise dans 1 min)")
                    }
                }
                    .onFailure {
                        currentCoroutineContext().ensureActive()
                        TelegramLog.e("job", "reconnaissance $kind a échoué: ${it::class.java.simpleName}: ${it.message}", it)
                    }
            }
            }
            if (finished == null) {
                TelegramLog.w("job", "passage arrêté après ${JOB_BUDGET_MS / 60_000} min (la suite reprend au prochain passage)")
            }
            progress.cancel()
            applicationContext.cancelNotification(Notifications.ID_TELEGRAM_SYNC_PROGRESS)
            preferences.foregroundUsedMs += System.currentTimeMillis() - foregroundStart
            foregroundStart = 0L
            // Un canal n'est pas fini : on reprend dans une minute au lieu d'attendre midi.
            // Pareil pour une reconnaissance pas finie : sinon des centaines de titres attendraient des jours.
            if (manager.hasIncompleteChannels() || recognitionUnfinished) {
                TelegramLog.i("job", "${if (recognitionUnfinished) "reconnaissance" else "lecture d'un canal"} pas finie : reprise dans 1 min")
                continueSoon(applicationContext)
            }
        }

        // Œuvres sauvegardées : elles reprennent les nouveaux fichiers trouvés par la synchro.
        val savedWorkManager: TelegramSavedWorkManager = Injekt.get()
        val updates = runCatching { savedWorkManager.refreshAll() }
            .onFailure {
                currentCoroutineContext().ensureActive()
                TelegramLog.e("job", "mise à jour des œuvres sauvegardées impossible: ${it::class.java.simpleName}: ${it.message}", it)
            }
            .getOrDefault(emptyList())
        TelegramLog.i("job", "FIN œuvres sauvegardées mises à jour=${updates.size}")

        if (preferences.notificationsEnabled && updates.isNotEmpty()) {
            TelegramSyncNotifier(applicationContext).notifySavedWorks(updates)
        }

        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = ForegroundInfo(
        Notifications.ID_TELEGRAM_SYNC_PROGRESS,
        progressNotification("Lecture des canaux Telegram", null, 0, 0),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    /** Canal en cours, fichiers lus sur fichiers annoncés : la même chose que l'écran Telegram. */
    private fun showProgress(state: TelegramSyncState) {
        if (state !is TelegramSyncState.Syncing) return
        val readUntil = telegramReadUntilLabel(state.readUntilDate)
        val fraction = telegramReadFraction(state.readUntilDate, state.firstDate, state.lastDate)
        if (readUntil != null) {
            // Lecture chronologique : l'avancement se lit en date, la barre en jours de vie du canal.
            applicationContext.notify(
                Notifications.ID_TELEGRAM_SYNC_PROGRESS,
                progressNotification(state.title, "$readUntil · ${state.messages} fichiers", ((fraction ?: 0f) * 1000).toInt(), if (fraction != null) 1000 else 0),
            )
            return
        }
        val detail = buildString {
            append(state.phase.ifBlank { "Lecture" })
            if (state.messages > 0) {
                append(" · ${state.messages}")
                if (state.expected > 0) append(" / ${state.expected}")
                append(" fichiers")
            }
        }
        applicationContext.notify(
            Notifications.ID_TELEGRAM_SYNC_PROGRESS,
            progressNotification(state.title, detail, state.messages, state.expected),
        )
    }

    private fun progressNotification(title: String, detail: String?, done: Int, total: Int) =
        applicationContext.notificationBuilder(Notifications.CHANNEL_TELEGRAM_SYNC) {
            setSmallIcon(R.drawable.ic_refresh_24dp)
            setContentTitle(title)
            detail?.let { setContentText(it) }
            setOngoing(true)
            setSilent(true)
            setOnlyAlertOnce(true)
            if (total > 0) setProgress(total, done.coerceAtMost(total), false) else setProgress(0, 0, true)
        }.build()

    /**
     * TDLib doit être démarré pour restaurer la session. On attend un état
     * terminal avant de synchroniser, sans bloquer indéfiniment le worker.
     */
    private suspend fun awaitReady(authManager: TelegramAuthManager): Boolean {
        authManager.start()

        return withTimeoutOrNull(READY_TIMEOUT_MS) {
            authManager.authState.first { state ->
                state is TelegramAuthState.Ready ||
                    state is TelegramAuthState.Error ||
                    state is TelegramAuthState.Closed ||
                    state is TelegramAuthState.WaitingPhoneNumber ||
                    state is TelegramAuthState.WaitingRegistration
            }
            authManager.authState.value is TelegramAuthState.Ready
        } ?: false
    }

    companion object {
        private const val RECOGNIZE_BUDGET_MS = 12L * 60_000L

        /** Durée maximale d'un passage complet de la tâche (lecture et reconnaissance). */
        private const val JOB_BUDGET_MS = 50L * 60_000L

        /** Temps au premier plan que la lecture de fond s'accorde sur 24 h (Android en tolère 6 h). */
        private const val FOREGROUND_DAILY_MS = 4L * 3_600_000L
        private const val MIN_FOREGROUND_MS = 2L * 60_000L
        private const val DAY_MS = 24L * 3_600_000L

        /** Reconnaissance tant qu'un canal reste à lire : courte, la lecture est prioritaire. */
        private const val RECOGNIZE_WHILE_CRAWLING_MS = 2L * 60_000L

        private const val CONTINUE_WORK_NAME = "TelegramSync-continue"

        /**
         * Passage tout de suite (reconnaissance demandée depuis l'écran). Il tourne au premier plan,
         * avec sa notification : une coroutine de l'appli est gelée par certains téléphones dès que
         * l'appli passe en arrière-plan (vu sur Transsion : 284 s gelée, requêtes en délai dépassé).
         * Un passage déjà prévu ou en cours est gardé.
         */
        fun runNow(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<TelegramSyncJob>()
                .addTag(TAG)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            context.workManager.enqueueUniqueWork(
                CONTINUE_WORK_NAME,
                androidx.work.ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /** Relance unique de la lecture, une minute plus tard, tant qu'un canal reste à lire. */
        fun continueSoon(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<TelegramSyncJob>()
                .setInitialDelay(1, TimeUnit.MINUTES)
                .addTag(TAG)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            context.workManager.enqueueUniqueWork(
                CONTINUE_WORK_NAME,
                androidx.work.ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        private const val TAG = "TelegramSync"
        private const val DAILY_TAG = "TelegramSync-daily"
        private const val DAILY_WORK_NAME = "TelegramSync-daily"

        /** Ancienne tâche toutes les 15 min, remplacée par le passage de midi. */
        private const val LEGACY_PERIODIC_WORK_NAME = "TelegramSync-periodic"
        private const val READY_TIMEOUT_MS = 60_000L

        /** Heure locale du passage quotidien. */
        const val DAILY_HOUR = 12

        /**
         * Programme le passage de midi. Appelé au démarrage de l'appli et quand un réglage change :
         * un passage déjà prévu est gardé tel quel.
         */
        fun setupTask(context: Context) {
            val preferences: TelegramPreferences = Injekt.get()
            context.workManager.cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)
            if (!preferences.autoSyncEnabled) {
                context.workManager.cancelUniqueWork(DAILY_WORK_NAME)
                return
            }
            enqueueDaily(context, androidx.work.ExistingWorkPolicy.KEEP)
        }

        private fun ensureDaily(context: Context) {
            val preferences: TelegramPreferences = Injekt.get()
            if (preferences.autoSyncEnabled) enqueueDaily(context, androidx.work.ExistingWorkPolicy.KEEP)
        }

        /** Depuis le passage de midi en cours : le suivant démarre quand celui-ci se termine, à midi le lendemain. */
        private fun scheduleNextDaily(context: Context) {
            val preferences: TelegramPreferences = Injekt.get()
            if (preferences.autoSyncEnabled) enqueueDaily(context, androidx.work.ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

        private fun enqueueDaily(context: Context, policy: androidx.work.ExistingWorkPolicy) {
            val delay = millisUntilNextDaily(System.currentTimeMillis())
            val request = androidx.work.OneTimeWorkRequestBuilder<TelegramSyncJob>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .addTag(TAG)
                .addTag(DAILY_TAG)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            context.workManager.enqueueUniqueWork(DAILY_WORK_NAME, policy, request)
            TelegramLog.i("job", "prochain passage quotidien dans ${delay / 60_000} min (${policy.name})")
        }

        /** Temps jusqu'au prochain [DAILY_HOUR] h local (le lendemain s'il est déjà passé). */
        internal fun millisUntilNextDaily(now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long {
            val next = java.util.Calendar.getInstance(zone).apply {
                timeInMillis = now
                set(java.util.Calendar.HOUR_OF_DAY, DAILY_HOUR)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                if (timeInMillis <= now + MIN_DAILY_DELAY_MS) add(java.util.Calendar.DAY_OF_MONTH, 1)
            }
            return next.timeInMillis - now
        }

        /** Un passage qui finit à 12 h 00 ne se reprogramme pas pour 12 h 00 le même jour. */
        private const val MIN_DAILY_DELAY_MS = 10L * 60_000L
    }
}

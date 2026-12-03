package eu.kanade.tachiyomi.data.telegram.probe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramAuthManager
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramAuthState
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/**
 * Lance la [TelegramProbe] au premier plan. La lecture de fond Telegram est suspendue pendant la
 * sonde, pour que les mesures ne soient pas faussées par une autre lecture du même compte.
 */
class TelegramProbeJob(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val chatId = inputData.getLong(KEY_CHAT, 0L)
        if (chatId == 0L) return Result.failure()
        setForegroundSafely()
        applicationContext.workManager.cancelAllWorkByTag(SYNC_TAG)
        TelegramLog.i("sonde", "Lecture de fond Telegram suspendue pendant la sonde")

        val authManager: TelegramAuthManager = Injekt.get()
        authManager.start()
        val ready = withTimeoutOrNull(60_000L) {
            authManager.authState.first {
                it is TelegramAuthState.Ready || it is TelegramAuthState.Error ||
                    it is TelegramAuthState.Closed || it is TelegramAuthState.WaitingPhoneNumber
            } is TelegramAuthState.Ready
        } ?: false
        if (!ready) {
            TelegramLog.w("sonde", "TDLib pas prêt (${authManager.authState.value::class.java.simpleName}), sonde annulée")
            return Result.failure()
        }

        val outDir = File(applicationContext.getExternalFilesDir(null), "telegram-probe")
        return try {
            TelegramProbe(authManager.requireClient(), chatId, outDir) { progress ->
                applicationContext.notify(Notifications.ID_TELEGRAM_PROBE, notification(progress))
            }.run()
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            TelegramLog.w("sonde", "Sonde interrompue (stopReason=${if (Build.VERSION.SDK_INT >= 31) stopReason else -1})")
            throw e
        } catch (e: Throwable) {
            TelegramLog.e("sonde", "Sonde en échec : ${e.message}", e)
            Result.failure()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = ForegroundInfo(
        Notifications.ID_TELEGRAM_PROBE,
        notification("Démarrage"),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    private fun notification(detail: String) =
        applicationContext.notificationBuilder(Notifications.CHANNEL_TELEGRAM_SYNC) {
            setSmallIcon(R.drawable.ic_refresh_24dp)
            setContentTitle("Sonde Telegram")
            setContentText(detail)
            setOngoing(true)
            setSilent(true)
            setOnlyAlertOnce(true)
            setProgress(0, 0, true)
        }.build()

    companion object {
        const val KEY_CHAT = "chat"
        private const val SYNC_TAG = "TelegramSync"
        private const val WORK_NAME = "TelegramProbe"

        fun start(context: Context, chatId: Long) {
            val request = OneTimeWorkRequestBuilder<TelegramProbeJob>()
                .setInputData(workDataOf(KEY_CHAT to chatId))
                .build()
            context.workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/**
 * Déclencheur adb, réservé au shell (permission DUMP, inaccessible aux autres applis) :
 * `adb shell am broadcast -n <package>/eu.kanade.tachiyomi.data.telegram.probe.TelegramProbeReceiver --el chat <chatId>`
 */
class TelegramProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val chatId = intent.getLongExtra(TelegramProbeJob.KEY_CHAT, 0L)
        if (chatId == 0L) return
        if (intent.getBooleanExtra("reread", false)) {
            // Mesure : l'index du canal est effacé (réglages gardés) puis le canal est relu en entier.
            TelegramLog.i("sonde", "Relecture complète demandée pour le canal $chatId")
            val pending = goAsync()
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                try {
                    val manager = Injekt.get<eu.kanade.tachiyomi.data.telegram.index.TelegramIndexManager>()
                    manager.dropChannelIndex(chatId)
                    eu.kanade.tachiyomi.data.telegram.index.TelegramSyncJob.continueSoon(context)
                } finally {
                    pending.finish()
                }
            }
            return
        }
        TelegramLog.i("sonde", "Demande de sonde reçue pour le canal $chatId")
        TelegramProbeJob.start(context, chatId)
    }
}

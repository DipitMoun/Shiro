package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.data.media.EpisodeMediaValidator
import eu.kanade.tachiyomi.data.telegram.TelegramFileHeuristics
import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.data.telegram.TelegramPreferences
import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramChannelScraper
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramCrawlResult
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramFileKind
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramFileMetadata
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramMessageFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/**
 * Construit et maintient l'index des canaux suivis.
 *
 * Un seul verrou : deux synchronisations simultanées (onglet Telegram et
 * WorkManager) ne peuvent pas corrompre un index.
 */
class TelegramIndexManager(
    private val scraper: TelegramChannelScraper,
    private val store: TelegramIndexStore,
    private val preferences: TelegramPreferences,
    private val resolver: TelegramWorkResolver,
) {
    private val mutex = Mutex()
    private val aiMatcher: TelegramAiMatcher get() = resolver.ai

    /** Lecture chronologique des canaux (du plus ancien message au plus récent). */
    private val timeline = TelegramTimelineIndexer(scraper, store, preferences, resolver) { metadata, hint, username ->
        // Le rangement lit lui-même les numéros : ici, seulement le type du fichier (et le rejet des teasers).
        toIndexedFile(metadata, hint, username, parse = false)
    }

    /** Heure limite des questions au modèle pendant la construction d'index en cours. */
    @Volatile
    private var aiDeadline = 0L

    private val _syncState = MutableStateFlow<TelegramSyncState>(TelegramSyncState.Idle)
    val syncState: StateFlow<TelegramSyncState> = _syncState.asStateFlow()

    fun channels(): List<TelegramChannelIndex> = store.channels()

    fun channelSummaries(): List<TelegramChannelSummary> = store.channelSummaries()

    /** Vrai si un canal actif de ce type n'a pas encore été lu jusqu'au début. */
    fun hasIncompleteChannels(kind: TelegramMediaKind? = null): Boolean {
        val ids = kind?.let { preferences.enabledChatsFor(it) } ?: preferences.allChatIds
        val summaries = store.channelSummaries().associateBy { it.chatId }
        return ids.any { summaries[it]?.historyComplete != true }
    }

    fun channel(chatId: Long): TelegramChannelIndex? = store.channel(chatId)

    fun works(kind: TelegramMediaKind): List<TelegramWorkEntry> =
        store.channels().flatMap { channel ->
            when (kind) {
                TelegramMediaKind.VIDEO -> channel.videoWorks
                TelegramMediaKind.DOCUMENT -> channel.documentWorks
            }
        }

    // ------------------------------------------------------------------
    // Synchronisation
    // ------------------------------------------------------------------

    suspend fun syncChannel(
        chatId: Long,
        full: Boolean = false,
        allowBackfill: Boolean = true,
    ): TelegramSyncSummary = withContext(Dispatchers.IO) {
        TelegramTimelineReset.runIfNeeded()
        mutex.withLock { syncLocked(chatId, full, allowBackfill) }
    }

    private suspend fun syncLocked(
        chatId: Long,
        full: Boolean,
        allowBackfill: Boolean,
    ): TelegramSyncSummary {
        val syncStart = System.nanoTime()
        val existing = store.channel(chatId)
        val title = existing?.title
            ?: preferences.channelTitle(chatId)
            ?: "Canal Telegram"
        TelegramLog.i(
            "sync",
            "DÉBUT chatId=$chatId full=$full allowBackfill=$allowBackfill index_existant=${existing != null} " +
                "parcours=v${existing?.crawlVersion} fichiers=${existing?.files?.size ?: 0} oeuvres=${existing?.works?.size ?: 0} " +
                "complet=${existing?.historyComplete}",
        )

        val queuePosition = (_syncState.value as? TelegramSyncState.Syncing)
        val position = queuePosition?.current ?: 0
        val queueSize = queuePosition?.total ?: preferences.allChatIds.size
        fun report(phase: String, progress: TelegramTimelineIndexer.Progress? = null) {
            _syncState.value = TelegramSyncState.Syncing(
                chatId = chatId,
                title = title,
                current = position,
                total = queueSize.coerceAtLeast(1),
                phase = phase,
                messages = progress?.files ?: 0,
                readUntilDate = progress?.readUntilDate ?: 0L,
                firstDate = progress?.firstDate ?: 0L,
                lastDate = progress?.lastDate ?: 0L,
            )
        }
        report("Connexion au canal")

        return try {
            val info = TelegramLog.timed("sync", "chatId=$chatId getChannelInfo") {
                scraper.getChannelInfo(chatId)
            }
            if (info.photoPath == null) {
                TelegramLog.w("sync", "chatId=$chatId pas de photo de canal (téléchargement échoué, expiré ou canal sans photo)")
            }

            // Une synchro rapide (ouverture d'un canal) ne lance pas la première lecture complète : c'est
            // le travail de la lecture de fond, qui l'écrit au fur et à mesure.
            val timelineRead = existing?.crawlVersion == TelegramTimelineIndexer.CRAWL_VERSION
            if (!timelineRead && existing != null && !allowBackfill && !full) {
                TelegramLog.i("sync", "chatId=$chatId pas encore lu par la lecture chronologique : synchro rapide ignorée")
                _syncState.value = TelegramSyncState.Idle
                return TelegramSyncSummary(
                    channel = existing,
                    newFiles = 0,
                    newEpisodes = 0,
                    newWorks = emptyList(),
                    messagesScanned = existing.messagesScanned,
                    historyComplete = existing.historyComplete,
                )
            }

            val base = if (full) null else existing
            val outcome = timeline.sync(
                chatId = chatId,
                info = info,
                existing = base,
                filters = filtersFor(chatId),
                kindHint = kindHint(chatId),
                budgetMs = if (allowBackfill) TIMELINE_BUDGET_MS else QUICK_BUDGET_MS,
            ) { progress -> report("Lecture du canal", progress) }
            val index = outcome.index
            preferences.rememberChannel(chatId, info.title)
            logWorks("sync", chatId, index.works)

            val previousIds = existing?.works.orEmpty().mapTo(HashSet()) { it.id }
            _syncState.value = TelegramSyncState.Idle
            TelegramLog.i(
                "sync",
                "FIN chatId=$chatId en ${(System.nanoTime() - syncStart) / 1_000_000} ms: nouveaux_fichiers=${outcome.newFiles} " +
                    "fichiers_total=${index.files.size} oeuvres=${index.works.size} complet=${index.historyComplete}",
            )
            TelegramSyncSummary(
                channel = index,
                newFiles = outcome.newFiles,
                newEpisodes = outcome.newFiles,
                // La première lecture d'un canal ne signale pas des centaines de « nouvelles » œuvres.
                newWorks = if (existing?.historyComplete != true || !timelineRead) emptyList() else
                    index.works.filter { it.id !in previousIds && it.title != UNSORTED_TITLE }.map { it.displayTitle },
                messagesScanned = index.messagesScanned,
                historyComplete = outcome.complete,
            )
        } catch (t: Throwable) {
            TelegramLog.e("sync", "ÉCHEC chatId=$chatId après ${(System.nanoTime() - syncStart) / 1_000_000} ms: ${t::class.java.simpleName}: ${t.message}", t)
            _syncState.value = TelegramSyncState.Error(t.message ?: "Synchronisation échouée")
            throw t
        }
    }

    /**
     * Scanne tout l'historique d'un canal, par tranches successives, jusqu'à
     * atteindre le début ou épuiser le budget. Reprenable : chaque passe
     * enregistre son curseur, une interruption ne perd rien.
     */
    suspend fun scanFullHistory(chatId: Long, maxPasses: Int = 40): Int {
        var total = 0
        repeat(maxPasses) { pass ->
            // Reprise au point de lecture : relire depuis zéro jetterait ce qui est déjà rangé.
            val summary = syncChannel(chatId)
            total += summary.messagesScanned

            val channel = store.channel(chatId) ?: return total
            if (channel.historyComplete) return total
            if (summary.messagesScanned == 0) return total
        }
        return total
    }

    /** Rejoint le canal puis rafraîchit son index. */
    suspend fun joinChannel(chatId: Long): TelegramSyncSummary {
        scraper.joinChannel(chatId)
        return syncChannel(chatId)
    }

    /**
     * Synchronise les canaux actifs. Avec [kind], seuls les canaux de ce type sont parcourus : la
     * synchro des animés et celle des mangas sont deux passes distinctes. [skip] écarte des canaux
     * déjà passés dans une passe précédente (un canal en mode vidéo et document n'est lu qu'une fois).
     */
    suspend fun syncAll(
        full: Boolean = false,
        kind: TelegramMediaKind? = null,
        skip: Set<Long> = emptySet(),
    ): List<TelegramSyncSummary> {
        // Une seule lecture globale à la fois : une seconde (bouton pendant la lecture de fond) se
        // disputerait le verrou de chaque canal et ferait expirer les tranches.
        TelegramTimelineReset.runIfNeeded()
        if (!syncAllMutex.tryLock()) {
            TelegramLog.i("syncAll", "type=${kind ?: "tous"} ignoré : une lecture est déjà en cours")
            return emptyList()
        }
        try {
            return syncAllLocked(full, kind, skip)
        } finally {
            syncAllMutex.unlock()
        }
    }

    private val syncAllMutex = Mutex()

    /** Vrai pendant une lecture globale (tâche de fond ou bouton). */
    val isSyncAllRunning: Boolean get() = syncAllMutex.isLocked

    private suspend fun syncAllLocked(
        full: Boolean,
        kind: TelegramMediaKind?,
        skip: Set<Long>,
    ): List<TelegramSyncSummary> {
        // Dans l'ordre d'activation : le premier canal activé est lu en premier.
        val ids = preferences.ordered(kind?.let { preferences.enabledChatsFor(it) } ?: preferences.allChatIds)
            .filterNot { it in skip }
        val results = mutableListOf<TelegramSyncSummary>()
        val allStart = System.nanoTime()
        TelegramLog.i(
            "syncAll",
            "DÉBUT type=${kind ?: "tous"} full=$full canaux_actifs=${ids.size} ids=$ids " +
                "video=${preferences.enabledChatsFor(TelegramMediaKind.VIDEO)} " +
                "doc=${preferences.enabledChatsFor(TelegramMediaKind.DOCUMENT)} " +
                "désactivés_video=${preferences.disabledVideoChats} désactivés_doc=${preferences.disabledDocChats}",
        )

        // Un canal à la fois, lu jusqu'au bout (tranche après tranche, chacune enregistrée) avant de
        // passer au suivant. Un arrêt du système ne fait perdre que la tranche en cours.
        ids.forEachIndexed { index, chatId ->
            val title = preferences.channelTitle(chatId) ?: "Canal Telegram"
            val channelStart = System.nanoTime()
            var firstPass = true
            while (true) {
                _syncState.value = TelegramSyncState.Syncing(
                    chatId = chatId,
                    title = title,
                    current = index,
                    total = ids.size,
                    phase = if (firstPass) "En attente" else "Suite de la lecture",
                )
                val summary = runCatching {
                    withTimeoutOrNull(SYNC_TIMEOUT_MS) {
                        syncChannel(chatId, full && firstPass, allowBackfill = true)
                    }
                }
                    .onFailure {
                        // Tâche annulée (et non simple délai d'un canal) : on s'arrête, on ne passe pas aux canaux suivants.
                        currentCoroutineContext().ensureActive()
                        TelegramLog.w("syncAll", "chatId=$chatId ignoré: ${it::class.java.simpleName}: ${it.message}", it)
                    }
                    .getOrNull()
                firstPass = false
                if (summary == null) {
                    TelegramLog.w("syncAll", "chatId=$chatId tranche sans résultat (délai ${SYNC_TIMEOUT_MS} ms ou erreur), reprise au prochain passage")
                    break
                }
                results += summary
                if (summary.historyComplete) break
                val elapsed = (System.nanoTime() - channelStart) / 1_000_000
                if (elapsed > CHANNEL_BUDGET_MS) {
                    TelegramLog.i("syncAll", "chatId=$chatId lecture en cours depuis ${elapsed / 1000} s : la suite reprend au prochain passage")
                    break
                }
            }
        }

        preferences.lastGlobalSync = System.currentTimeMillis()
        _syncState.value = TelegramSyncState.Idle
        TelegramLog.i(
            "syncAll",
            "FIN en ${(System.nanoTime() - allStart) / 1_000_000} ms: réussis=${results.size}/${ids.size} " +
                "nouveaux_fichiers=${results.sumOf { it.newFiles }}",
        )
        return results
    }

    /** Un verrou par type : reconnaître les animés ne bloque pas la reconnaissance des mangas. */
    private val recognizeMutexes = TelegramMediaKind.entries.associateWith { Mutex() }

    /**
     * Reconnaît les œuvres encore inconnues de tous les canaux actifs. Lente à
     * cause des limites des services (AniList ~90 requêtes/min), donc lancée
     * après la synchro et jamais en même temps qu'une autre passe.
     */
    /**
     * Reconnaissance demandée depuis l'écran : elle continue quand on quitte l'écran ou l'appli
     * (elle tournait avant dans la portée de l'écran et mourait avec lui, sans rien dire).
     */
    private val backgroundScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    fun recognizeAllInBackground(kind: TelegramMediaKind? = null, onDone: suspend (Int) -> Unit = {}) {
        backgroundScope.launch {
            val recognized = runCatching { recognizeAll(kind) }
                .onFailure { TelegramLog.e("recognize", "reconnaissance en arrière-plan impossible: ${it::class.java.simpleName}: ${it.message}", it) }
                .getOrDefault(0)
            runCatching { onDone(recognized) }
        }
    }

    suspend fun recognizeAll(kind: TelegramMediaKind? = null): Int {
        val kinds = kind?.let { listOf(it) } ?: TelegramMediaKind.entries
        return kinds.sumOf { recognizeKind(it) }
    }

    private suspend fun recognizeKind(kind: TelegramMediaKind): Int {
        val mutex = recognizeMutexes.getValue(kind)
        if (!mutex.tryLock()) {
            TelegramLog.i("recognize", "$kind déjà en cours, appel ignoré")
            return 0
        }
        val start = System.nanoTime()
        val ids = preferences.enabledChatsFor(kind)
        TelegramLog.i("recognize", "DÉBUT type=$kind canaux actifs=$ids")
        return try {
            var total = 0
            ids.forEach { chatId ->
                total += runCatching { recognizePending(chatId, kind) }
                    .onFailure {
                        currentCoroutineContext().ensureActive()
                        TelegramLog.w("recognize", "chatId=$chatId impossible: ${it::class.java.simpleName}: ${it.message}", it)
                    }
                    .getOrDefault(0)
            }
            TelegramLog.i("recognize", "FIN type=$kind en ${(System.nanoTime() - start) / 1_000_000} ms: reconnues=$total")
            total
        } finally {
            mutex.unlock()
            if (_syncState.value is TelegramSyncState.Syncing) {
                _syncState.value = TelegramSyncState.Idle
            }
        }
    }

    /** Efface l'index d'un canal sans toucher à ses réglages : la prochaine synchro le relit en entier. */
    suspend fun dropChannelIndex(chatId: Long) = mutex.withLock {
        timeline.forget(chatId)
        store.deleteChannel(chatId)
    }

    fun removeChannel(chatId: Long) {
        timeline.forget(chatId)
        store.deleteChannel(chatId)
        preferences.forgetChannel(chatId)
    }

    /**
     * Re-parse localement les index produits par une version antérieure du
     * parseur. Aucun appel Telegram : les noms et légendes sont déjà stockés.
     */
    suspend fun rebuildIfNeeded(): Int = withContext(Dispatchers.IO) {
        mutex.withLock { rebuildLocked(chatId = null) }
    }

    /**
     * Re-parse tous les index un par un. Contrairement à [rebuildIfNeeded],
     * ne garde pas tous les canaux en mémoire : important sur mobile avec un
     * index principal de plusieurs dizaines de Mo.
     */
    suspend fun rebuildAllIfNeeded(): Int = withContext(Dispatchers.IO) {
        var rebuilt = 0
        store.channelIds().forEach { chatId ->
            rebuilt += mutex.withLock { rebuildLocked(chatId) }
        }
        rebuilt
    }

    /**
     * Re-parse local d'un seul canal, sans réseau. [onOpen] : simple ouverture du canal ; un canal de
     * la lecture chronologique est déjà rangé à jour, rien à refaire.
     */
    suspend fun rebuildChannel(chatId: Long, onOpen: Boolean = false): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (store.channel(chatId)?.crawlVersion == TelegramTimelineIndexer.CRAWL_VERSION) {
                if (onOpen) return@withLock 0
                timeline.rebuildLocked(chatId)
                1
            } else {
                rebuildLocked(chatId)
            }
        }
    }

    /**
     * Re-parse localement les index produits par une version antérieure du
     * parseur. Aucun appel Telegram : les noms et légendes sont déjà stockés.
     */
    private suspend fun rebuildLocked(chatId: Long?, force: Boolean = false): Int {
        var rebuilt = 0

        // Une synchro mono-canal ne doit jamais décoder les index des autres
        // canaux : c'était le principal coût caché de l'ouverture d'une collection.
        val channels = if (chatId != null) {
            listOfNotNull(store.channel(chatId))
        } else {
            store.channels()
        }
        channels.forEach { channel ->
            if (chatId != null && channel.chatId != chatId) return@forEach
            // Seuls les index d'avant la récupération des documents sont
            // reconstruits. Les mises à jour de parseur/classification sont
            // appliquées à la volée (recherche/sources), sans reparcourir les
            // dizaines de milliers de fichiers à chaque montée de version.
            if (!force && channel.indexVersion >= LEGACY_REBUILD_VERSION) return@forEach

            val files = channel.files.mapNotNull { file ->
                val kind = if (file.mediaKind == TelegramMediaKind.VIDEO) {
                    TelegramTitleParser.Kind.VIDEO
                } else {
                    TelegramTitleParser.Kind.DOCUMENT
                }
                val parsed = TelegramTitleParser.parse(
                    fileName = file.fileName,
                    caption = file.caption,
                    kind = kind,
                    channelUsername = channel.username,
                )
                val title = parsed.title.ifBlank { UNSORTED_TITLE }
                if (TelegramFileHeuristics.isUnsupportedFile(file.fileName, file.mimeType)) {
                    return@mapNotNull null
                }
                val isDocument = TelegramFileHeuristics.isComicDocument(file.fileName, file.mimeType)
                val isVideo = !isDocument &&
                    TelegramFileHeuristics.isVideoFile(file.fileName, file.mimeType)
                val mediaKind = when {
                    isDocument -> TelegramMediaKind.DOCUMENT
                    isVideo -> TelegramMediaKind.VIDEO
                    else -> file.mediaKind
                }

                file.copy(
                    mediaKind = mediaKind,
                    title = title,
                    season = parsed.season,
                    episode = parsed.episode,
                    episodeEnd = parsed.episodeEnd,
                    chapterStart = parsed.chapterStart,
                    chapterEnd = parsed.chapterEnd,
                    volume = parsed.volume,
                    language = parsed.language,
                    variant = parsed.variant,
                )
            }.filterNot {
                it.mediaKind == TelegramMediaKind.VIDEO &&
                    EpisodeMediaValidator.isTooSmall(it.sizeBytes)
            }

            val (works, indexed) = buildIndex(
                chatId = channel.chatId,
                channelTitle = channel.title,
                files = files,
                previousWorks = channel.works.associateBy { it.id },
                contexts = channel.contexts,
            )

            store.writeChannel(
                channel.copy(
                    indexVersion = INDEX_VERSION,
                    // Une simple mise à niveau de parseur/classification ne doit
                    // pas relancer un scan réseau complet de tous les canaux.
                    // Seuls les index d'avant la récupération des documents (v8)
                    // nécessitent une resynchronisation.
                    needsRescan = channel.indexVersion < 8,
                    files = indexed.sortedByDescending { it.date },
                    works = works.sortedBy { it.title.lowercase() },
                ),
                keepInMemory = false,
            )
            rebuilt++
        }

        return rebuilt
    }

    // ------------------------------------------------------------------
    // Construction de l'index
    // ------------------------------------------------------------------

    private val trailingEpisode = Regex(
        """(?i)^\s*(.+?)[\s._-]+0*(\d{1,3})(?:\s*(?:VF|VOSTFR|VOST|VO|MULTI|HD|FHD|4K))?\s*$""",
    )

    /**
     * Types de messages à lire dans un canal : les vidéos pour les animés, les documents pour les
     * scans (et pour les animés aussi, car beaucoup d'épisodes sont envoyés en .mkv « document »),
     * et toujours les images, qui portent les annonces d'œuvres.
     */
    private fun filtersFor(chatId: Long): List<TelegramMessageFilter> {
        val video = chatId in preferences.videoChats
        return buildList {
            if (video) add(TelegramMessageFilter.VIDEO)
            add(TelegramMessageFilter.DOCUMENT)
            add(TelegramMessageFilter.PHOTO)
        }
    }

    private fun kindHint(chatId: Long): TelegramMediaKind? {
        val video = chatId in preferences.videoChats
        val doc = chatId in preferences.docChats
        return when {
            video && !doc -> TelegramMediaKind.VIDEO
            doc && !video -> TelegramMediaKind.DOCUMENT
            else -> null
        }
    }

    private fun toIndexedFile(
        metadata: TelegramFileMetadata,
        hint: TelegramMediaKind?,
        channelUsername: String?,
        parse: Boolean = true,
    ): TelegramIndexedFile? {
        val mime = metadata.mimeType.orEmpty().lowercase()
        val extension = metadata.fileName.substringAfterLast('.', "").lowercase()

        if (TelegramFileHeuristics.isUnsupportedFile(metadata.fileName, metadata.mimeType)) {
            return null
        }

        // Un fichier vidéo reste une vidéo, même si Telegram l'a envoyé comme
        // document. Les images/archives restent des documents, même dans un
        // canal configuré en mode Vidéo (sinon une capture devient un épisode).
        val isComic = TelegramFileHeuristics.isComicDocument(metadata.fileName, metadata.mimeType)
        // Un canal configuré en « Vidéo » ne doit pas transformer un .cbz/.pdf
        // en épisode : l'extension et le MIME priment sur le mode du canal.
        val isVideoLike = !isComic &&
            (
                metadata.kind == TelegramFileKind.VIDEO ||
                    metadata.kind == TelegramFileKind.ANIMATION ||
                    metadata.kind == TelegramFileKind.VIDEO_NOTE ||
                    mime.startsWith("video/") ||
                    extension in VIDEO_EXTENSIONS
                )

        val mediaKind = when {
            isComic -> TelegramMediaKind.DOCUMENT
            isVideoLike -> TelegramMediaKind.VIDEO
            hint == TelegramMediaKind.VIDEO -> TelegramMediaKind.VIDEO
            hint == TelegramMediaKind.DOCUMENT -> TelegramMediaKind.DOCUMENT
            else -> TelegramMediaKind.DOCUMENT
        }

        if (mediaKind == TelegramMediaKind.DOCUMENT && !isComic) return null

        if (metadata.kind == TelegramFileKind.AUDIO ||
            metadata.kind == TelegramFileKind.VOICE_NOTE ||
            metadata.kind == TelegramFileKind.PHOTO
        ) {
            return null
        }

        val parserKind = if (mediaKind == TelegramMediaKind.VIDEO) {
            TelegramTitleParser.Kind.VIDEO
        } else {
            TelegramTitleParser.Kind.DOCUMENT
        }

        val parsed = if (parse) {
            TelegramTitleParser.parse(
                fileName = metadata.fileName,
                caption = metadata.caption,
                kind = parserKind,
                channelUsername = channelUsername,
            )
        } else {
            null
        }

        val workTitle = parsed?.title?.ifBlank { UNSORTED_TITLE } ?: UNSORTED_TITLE
        val workId = workId(metadata.chatId, workTitle, parsed?.season)

        // Les vidéos trop légères sont des teasers/trailers : on les écarte pour
        // ne pas polluer les épisodes. Les documents (mangas, PDF, archives)
        // n'ont aucune limite de taille.
        if (mediaKind == TelegramMediaKind.VIDEO &&
            EpisodeMediaValidator.isTooShort(metadata.durationSeconds, metadata.sizeBytes)
        ) {
            return null
        }

        return TelegramIndexedFile(
            fileId = metadata.fileId,
            messageId = metadata.messageId,
            chatId = metadata.chatId,
            fileName = metadata.fileName,
            caption = metadata.caption,
            sizeBytes = metadata.sizeBytes,
            mimeType = metadata.mimeType,
            durationSeconds = metadata.durationSeconds,
            date = metadata.date,
            threadId = metadata.messageThreadId,
            mediaKind = mediaKind,
            title = workTitle,
            season = parsed?.season,
            episode = parsed?.episode,
            episodeEnd = parsed?.episodeEnd,
            chapterStart = parsed?.chapterStart,
            chapterEnd = parsed?.chapterEnd,
            language = parsed?.language,
            variant = parsed?.variant,
            workId = workId,
            albumId = metadata.albumId,
            volume = parsed?.volume,
        )
    }

    private fun merge(
        existing: List<TelegramIndexedFile>,
        incoming: List<TelegramIndexedFile>,
    ): List<TelegramIndexedFile> {
        // Un message Telegram ne porte qu'un fichier : l'identifiant de message
        // est la clé stable. Les fileId TDLib, eux, peuvent changer d'une
        // session à l'autre et dupliquaient les entrées.
        val byKey = existing.associateBy { fileKey(it) }.toMutableMap()
        incoming.forEach { byKey[fileKey(it)] = it }
        return byKey.values.toList()
    }

    private fun fileKey(file: TelegramIndexedFile): Long =
        if (file.messageId > 0L) file.messageId else -file.fileId.toLong()

    /**
     * Certains exports ont un titre « Black Clover 84 » au lieu de
     * « Black Clover » + épisode 84. Sans ce rattrapage, l'épisode devient une
     * œuvre non reconnue séparée et manque dans l'œuvre principale.
     */
    /**
     * « Confidence Queen - 01 » avec l'épisode 1 déjà lu : le « - 01 » n'a rien à
     * faire dans le titre, sinon chaque épisode devient une œuvre. Le suffixe
     * n'est retiré que s'il est séparé par un tiret ou deux-points ET égal au
     * numéro détecté, pour ne pas toucher « Mob Psycho 100 ».
     */
    private fun stripEpisodeSuffix(file: TelegramIndexedFile): TelegramIndexedFile {
        val number = file.episode ?: file.chapterStart ?: return file
        val match = episodeSuffix.find(file.title) ?: return file
        if (match.groupValues[2].toIntOrNull() != number) return file
        val base = match.groupValues[1].trim().trimEnd('-', '–', ':', '|', '.').trim()
        if (base.length < 2) return file
        TelegramLog.d(
            "sync",
            "suffixe d'épisode retiré: ${TelegramLog.clip(file.title)} → ${TelegramLog.clip(base)} " +
                "(nom=${TelegramLog.clip(file.fileName, 50)} légende=${TelegramLog.clip(file.caption, 50)})",
        )
        return file.copy(title = base)
    }

    private val episodeSuffix = Regex("""^(.+?)\s*[-–:|]\s*0*(\d{1,4})\s*$""")

    private fun recoverTrailingEpisode(file: TelegramIndexedFile): TelegramIndexedFile {
        if (file.mediaKind != TelegramMediaKind.VIDEO || file.episode != null) return file

        val match = trailingEpisode.find(file.title) ?: return file
        val base = match.groupValues[1].trim().trimEnd('-', '–', ':', '_', '.').trim()
        val number = match.groupValues[2].toIntOrNull()?.takeIf { it in 1..999 } ?: return file
        if (base.length < 2) return file

        return file.copy(
            title = base,
            episode = number,
        )
    }

    /**
     * « NNT Four Knights - Le jour de la résurrection » : un nom de chapitre après « - » ne fait pas
     * une œuvre. Quand au moins trois fichiers de documents partagent le même texte avant « - »,
     * dont deux avec un nom de chapitre, ils appartiennent à la série qui porte ce texte.
     */
    private fun collapseChapterTitles(
        files: List<TelegramIndexedFile>,
        titles: Map<Int, String>,
    ): Map<Int, String> {
        class Group(val display: String, var total: Int = 0, var withSuffix: Int = 0)

        val groups = HashMap<String, Group>()
        val prefixOf = HashMap<Int, String>()
        files.forEach { file ->
            val title = titles[file.fileId] ?: return@forEach
            if (file.mediaKind != TelegramMediaKind.DOCUMENT || title == UNSORTED_TITLE) return@forEach
            val hasSuffix = title.contains(" - ")
            val prefix = title.substringBefore(" - ").trim()
            if (prefix.length < 3) return@forEach
            val group = groups.getOrPut(prefix.lowercase()) { Group(prefix) }
            group.total++
            if (hasSuffix) group.withSuffix++
            prefixOf[file.fileId] = prefix.lowercase()
        }
        val collapsed = groups.filterValues { it.total >= 3 && it.withSuffix >= 2 }
        if (collapsed.isEmpty()) return titles
        return titles.mapValues { (fileId, title) ->
            val key = prefixOf[fileId]
            if (key != null && collapsed.containsKey(key)) collapsed.getValue(key).display else title
        }
    }

    /**
     * Fichiers nommés « série + titre du chapitre » (« One Piece haut peuple bas peuple ») : ce n'est
     * pas une œuvre, c'est un chapitre de la série. Un titre qui commence par celui d'une série plus
     * fournie du même canal y est rattaché :
     * - sans réseau quand c'est évident (1 ou 2 fichiers sous une série d'au moins 5) ;
     * - par le modèle sinon, qui distingue un titre de chapitre d'une suite ou d'un spin-off.
     * Une entrée qu'AniList connaît comme œuvre à part (« Naruto Shippuden ») reste une œuvre.
     */
    private suspend fun foldChapterTitles(
        chatId: Long,
        files: List<TelegramIndexedFile>,
        titles: Map<Int, String>,
    ): Map<Int, String> {
        val documents = files.filter { it.mediaKind == TelegramMediaKind.DOCUMENT }
        if (documents.isEmpty()) return titles
        val counts = documents.mapNotNull { titles[it.fileId] }.filter { it != UNSORTED_TITLE }.groupingBy { it }.eachCount()
        fun words(title: String) = TelegramTitleParser.slug(title).replace('-', ' ').trim()
        // Un reste de nom de fichier (« Chapter », « Tome ») n'est jamais une série d'accueil.
        val parents = counts.filterValues { it >= PARENT_MIN_FILES }.keys
            .filterNot { TelegramFileHeuristics.isJunkTitle(it) || TelegramFileHeuristics.isGibberish(it) }
            .map { it to words(it) }
            .filter { it.second.isNotEmpty() }
            .sortedByDescending { it.second.length }
        if (parents.isEmpty()) return titles

        val folded = HashMap<String, String>()
        var asked = 0
        for ((child, childCount) in counts) {
            val childWords = words(child)
            val parent = parents.firstOrNull { (title, key) ->
                title != child && childWords.startsWith("$key ") && counts.getValue(title) > childCount
            } ?: continue
            val remainder = childWords.removePrefix(parent.second).trim()
            if (remainder.isEmpty() || SEQUEL_REMAINDER.matches(remainder)) continue

            val childWork = resolver.peek(child, null, TelegramMediaKind.DOCUMENT)
            val parentWork = resolver.peek(parent.first, null, TelegramMediaKind.DOCUMENT)
            if (childWork?.anilistId != null && childWork.anilistId != parentWork?.anilistId) continue

            val parentCount = counts.getValue(parent.first)
            val isChapter = when {
                childCount <= 2 && parentCount >= 5 -> true
                asked >= MAX_CHAPTER_QUESTIONS || System.currentTimeMillis() > aiDeadline -> false
                else -> {
                    asked++
                    val samples = documents.filter { titles[it.fileId] == child }.take(5).map { it.fileName }
                    aiMatcher.chapterOf(parent.first, child, samples, TelegramMediaKind.DOCUMENT) ?: false
                }
            }
            if (isChapter) folded[child] = parent.first
        }
        if (folded.isEmpty()) return titles
        TelegramLog.i(
            "index",
            "chatId=$chatId chapitres titrés rattachés à leur série: ${folded.size} " +
                folded.entries.take(8).joinToString(" | ") { "${TelegramLog.clip(it.key, 40)} → ${TelegramLog.clip(it.value, 30)}" },
        )
        return titles.mapValues { (_, title) -> folded[title] ?: title }
    }

    /** Une annonce d'œuvre exploitable : le titre déjà nettoyé par le parseur. */
    private class Announcement(val messageId: Long, val threadId: Long, val title: String)

    private fun mergeContexts(
        old: List<TelegramContextEntry>,
        fresh: List<TelegramContextEntry>,
    ): List<TelegramContextEntry> =
        (old + fresh).distinctBy { it.messageId }.sortedBy { it.messageId }.takeLast(MAX_CONTEXTS)

    /**
     * Le titre d'œuvre de chaque annonce, dans l'ordre des messages. Seule la première ligne compte
     * (le reste est un résumé), et un texte qui n'est pas un titre (publicité, phrase, numéro) est écarté.
     */
    private suspend fun announcementTitles(contexts: List<TelegramContextEntry>, chatId: Long): List<Announcement> {
        if (contexts.isEmpty()) return emptyList()
        val start = System.nanoTime()
        TelegramLog.d("index", "chatId=$chatId étape annonces: ${contexts.size} messages à analyser")
        return contexts.sortedBy { it.messageId }.mapNotNull { context ->
            // Point d'arrêt : une synchro annulée (délai, arrêt de la tâche) s'arrête ici.
            currentCoroutineContext().ensureActive()
            val itemStart = System.nanoTime()
            val line = TelegramTitleParser.announcementLine(context.text)?.take(ANNOUNCEMENT_MAX_CHARS)
                ?: return@mapNotNull null
            val title = TelegramTitleParser.parse(
                fileName = null,
                caption = line,
                kind = TelegramTitleParser.Kind.DOCUMENT,
            ).title
            val unusable = title.isBlank() ||
                TelegramFileHeuristics.isGibberish(title) ||
                TelegramFileHeuristics.isJunkTitle(title)
            val itemMs = (System.nanoTime() - itemStart) / 1_000_000
            if (itemMs > SLOW_PARSE_MS) {
                TelegramLog.w("index", "chatId=$chatId annonce LENTE ($itemMs ms) msg=${context.messageId}: ${TelegramLog.clip(context.text.replace('\n', ' '), 200)}")
            }
            if (unusable) null else Announcement(context.messageId, context.threadId, title)
        }.also {
            TelegramLog.d(
                "index",
                "chatId=$chatId annonces exploitables=${it.size} sur ${contexts.size} messages en ${(System.nanoTime() - start) / 1_000_000} ms",
            )
        }
    }

    /**
     * L'annonce qui précède [file] dans le canal : c'est elle qui nomme les fichiers postés dessous.
     * Dans un forum, on cherche d'abord dans le même sujet.
     */
    private fun announcementFor(file: TelegramIndexedFile, announcements: List<Announcement>): String? {
        if (announcements.isEmpty() || file.messageId <= 0L) return null
        val pool = if (file.threadId != 0L) {
            announcements.filter { it.threadId == file.threadId }.ifEmpty { announcements }
        } else {
            announcements
        }
        // Dernière annonce strictement plus ancienne que le fichier (liste triée par message).
        var low = 0
        var high = pool.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (pool[mid].messageId < file.messageId) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return pool.getOrNull(found)?.title
    }

    /**
     * Les index construits avant la lecture des annonces n'en ont aucune : on relit une fois, pour un
     * canal qui a des fichiers sans nom d'œuvre, les messages situés autour d'eux, puis on regroupe
     * à nouveau. Une seule fois par canal ([TelegramChannelIndex.contextsScanned]).
     */
    private suspend fun backfillContexts(index: TelegramChannelIndex) {
        if (index.contextsScanned) return
        val unsortedIds = index.works.filter { it.title == UNSORTED_TITLE }.map { it.id }.toSet()
        val orphans = index.files.filter { it.workId in unsortedIds && it.messageId > 0L }
        if (orphans.isEmpty()) {
            store.writeChannel(index.copy(contextsScanned = true))
            return
        }
        val step = if (orphans.first().messageId >= (1L shl 20)) 1L shl 20 else 1L
        val newest = orphans.maxOf { it.messageId }
        val oldest = (orphans.minOf { it.messageId } - CONTEXT_MARGIN_MESSAGES * step).coerceAtLeast(1L)
        val found = TelegramLog.timed("sync", "chatId=${index.chatId} relecture des annonces") {
            scraper.scanContexts(index.chatId, newest, oldest, maxPages = CONTEXT_MAX_PAGES)
        }
        TelegramLog.i(
            "sync",
            "chatId=${index.chatId} annonces relues: ${found.size} messages avec texte pour ${orphans.size} orphelins",
        )
        found.take(12).forEach {
            TelegramLog.d("sync", "chatId=${index.chatId} annonce msg=${it.messageId} fil=${it.threadId} texte=${TelegramLog.clip(it.text, 120)}")
        }
        store.writeChannel(index.copy(contexts = mergeContexts(index.contexts, found), contextsScanned = true))
        rebuildLocked(index.chatId, force = true)
    }

    private suspend fun buildIndex(
        chatId: Long,
        channelTitle: String,
        files: List<TelegramIndexedFile>,
        previousWorks: Map<String, TelegramWorkEntry>,
        contexts: List<TelegramContextEntry> = emptyList(),
        allowAi: Boolean = true,
    ): Pair<List<TelegramWorkEntry>, List<TelegramIndexedFile>> {
        val forced = preferences.forcedWork(chatId)
        val announcements = announcementTitles(contexts, chatId)
        // Le modèle a un temps borné par construction : le reste des questions passe à la suivante.
        aiDeadline = if (allowAi) System.currentTimeMillis() + AI_BUDGET_MS else 0L

        // Nettoyage des doublons historiques : même message = même fichier.
        val uniqueFiles = files
            .groupBy { if (it.messageId > 0L) it.messageId else -it.fileId.toLong() }
            .values
            .map { entries -> recoverTrailingEpisode(stripEpisodeSuffix(entries.first())) }

        fun isJunk(title: String) = title == UNSORTED_TITLE ||
            TelegramFileHeuristics.isGibberish(title) ||
            TelegramFileHeuristics.isJunkTitle(title)

        // Fichiers envoyés ensemble (album Telegram) : le titre porté par l'un d'eux vaut pour tous.
        val albumTitles = uniqueFiles
            .filter { it.albumId != 0L && it.title.isNotBlank() && !isJunk(it.title) }
            .groupBy { it.albumId }
            .mapValues { (_, members) -> members.groupingBy { it.title }.eachCount().maxBy { it.value }.key }

        TelegramLog.d("index", "chatId=$chatId étape titres: ${uniqueFiles.size} fichiers")
        val titles = foldChapterTitles(
            chatId,
            uniqueFiles,
            collapseChapterTitles(uniqueFiles, uniqueFiles.associate { file ->
                // Un identifiant aléatoire ne devient jamais une œuvre : ces fichiers
                // sont regroupés dans une seule entrée « À trier ».
                val base = file.title.ifBlank { UNSORTED_TITLE }
                val junk = isJunk(base)
                // Un fichier sans nom d'œuvre prend celui de son album, sinon celui de l'annonce qui le
                // précède dans le canal.
                val fromAlbum = if (junk) albumTitles[file.albumId] else null
                val announced = if (junk && fromAlbum == null) announcementFor(file, announcements) else null
                file.fileId to (forced ?: fromAlbum ?: announced ?: if (junk) UNSORTED_TITLE else base)
            }),
        )

        // Échantillon des fichiers sans titre exploitable : sert à voir à quoi ressemblent les
        // chapitres orphelins (nom, légende, fil du forum) pour les rattacher à leur œuvre.
        val unsorted = uniqueFiles.filter { titles[it.fileId] == UNSORTED_TITLE }
        if (unsorted.isNotEmpty()) {
            TelegramLog.i("index", "chatId=$chatId à_trier=${unsorted.size} sur ${uniqueFiles.size} fichiers")
            unsorted.take(30).forEach {
                TelegramLog.d(
                    "index",
                    "chatId=$chatId à_trier: nom=${TelegramLog.clip(it.fileName)} " +
                        "légende=${TelegramLog.clip(it.caption.orEmpty())} fil=${it.threadId} msg=${it.messageId}",
                )
            }
        }

        TelegramLog.d("index", "chatId=$chatId étape regroupement")
        val grouping = TelegramWorkGrouper.group(
            uniqueFiles.map { file ->
                TelegramWorkGrouper.Input(
                    fileId = file.fileId,
                    title = titles.getValue(file.fileId),
                    season = file.season,
                    number = file.episodeNumber,
                    isDocument = file.mediaKind == TelegramMediaKind.DOCUMENT,
                )
            },
        )

        val byFile = uniqueFiles.associateBy { it.fileId }

        val groups = grouping.groupBy { it.title to it.season }.map { (key, members) ->
            val (baseTitle, season) = key
            val mediaKind = byFile.getValue(members.first().fileId).mediaKind
            val previous = previousWorks[workId(chatId, baseTitle, season)]

            // La synchronisation ne fait jamais d'appel réseau : on réutilise
            // l'index précédent ou le cache du résolveur. Ce qui reste inconnu
            // est traité ensuite par recognizePending().
            val metadata = when {
                previous != null && (previous.anilistId != null || previous.providerId != null) ->
                    previous.toResolved()
                else -> resolver.peek(baseTitle, season, mediaKind, forced)
                    ?: previous?.toResolved()
                    ?: TelegramResolvedWork(query = baseTitle, title = baseTitle)
            }

            GroupedWork(
                title = baseTitle,
                season = season,
                mediaKind = mediaKind,
                fileIds = members.map { it.fileId },
                metadata = metadata,
            )
        }

        // Deux groupes qui pointent vers la même entrée AniList sont la même
        // œuvre : Black Clover S2 et les épisodes 166-170, par exemple.
        val merged = groups
            .groupBy { group ->
                val meta = group.metadata
                when {
                    meta.anilistId != null -> Triple(group.mediaKind, "anilist", meta.anilistId.toString())
                    meta.providerId != null -> Triple(group.mediaKind, meta.provider.orEmpty(), meta.providerId)
                    else -> null
                }
            }
            .values
            .flatMap { sameWork ->
                if (sameWork.size == 1 ||
                    (sameWork.first().metadata.anilistId == null && sameWork.first().metadata.providerId == null)
                ) {
                    sameWork
                } else {
                    val dominant = sameWork.maxBy { it.fileIds.size }
                    listOf(
                        dominant.copy(
                            season = sameWork.map { it.season }.distinct().singleOrNull(),
                            fileIds = sameWork.flatMap { it.fileIds },
                        ),
                    )
                }
            }

        TelegramLog.d("index", "chatId=$chatId étape fusion: ${merged.size} groupes")
        val workIds = HashMap<Int, String>()
        val works = mergeSameWorks(chatId, merged).map { group ->
            val id = workId(chatId, group.title, group.season)
            group.fileIds.forEach { workIds[it] = id }

            val title = group.metadata.title?.takeIf { it.isNotBlank() } ?: group.title

            TelegramWorkEntry(
                id = id,
                chatId = chatId,
                mediaKind = group.mediaKind,
                title = title,
                baseTitle = group.title,
                season = group.season,
                anilistId = group.metadata.anilistId,
                provider = group.metadata.provider,
                providerId = group.metadata.providerId,
                coverUrl = group.metadata.coverUrl,
                description = group.metadata.description,
                genres = group.metadata.genres,
                year = group.metadata.year,
                totalEpisodes = group.metadata.totalEpisodes,
                status = group.metadata.status,
                matchScore = if (group.metadata.failed) -1.0 else group.metadata.score,
                candidates = group.metadata.candidates,
                fileCount = group.fileIds.size,
                episodeCount = group.fileIds
                    .mapNotNull { byFile[it]?.episodeNumber }
                    .distinct()
                    .size,
                lastFileDate = group.fileIds.maxOfOrNull { byFile[it]?.date ?: 0L } ?: 0L,
            )
        }.filter { it.fileCount > 0 }

        val indexed = uniqueFiles.map { file ->
            workIds[file.fileId]?.let { file.copy(workId = it) } ?: file
        }

        return works to indexed
    }

    /**
     * Deux œuvres non reconnues du même canal aux titres très proches (faute de frappe, autre
     * graphie, mot en plus) : le modèle dit si c'est la même série. Si oui, la plus petite rejoint la
     * plus fournie. Les œuvres reconnues ne sont jamais touchées : leur identifiant fait foi.
     */
    private suspend fun mergeSameWorks(chatId: Long, groups: List<GroupedWork>): List<GroupedWork> {
        fun recognized(group: GroupedWork) = group.metadata.anilistId != null || group.metadata.providerId != null
        val open = groups.filter { !recognized(it) && it.title != UNSORTED_TITLE }
        if (open.size < 2) return groups
        fun tokens(title: String) = TelegramTitleParser.slug(title).split('-').filter { it.length > 1 }.toSet()
        val tokenSets = open.associateWith { tokens(it.title) }

        val absorbed = HashMap<GroupedWork, GroupedWork>()
        var asked = 0
        val bySize = open.sortedByDescending { it.fileIds.size }
        for ((index, big) in bySize.withIndex()) {
            if (big in absorbed) continue
            for (small in bySize.drop(index + 1)) {
                if (asked >= MAX_SAME_WORK_QUESTIONS || System.currentTimeMillis() > aiDeadline) break
                if (small in absorbed || small.mediaKind != big.mediaKind || small.season != big.season) continue
                val a = tokenSets.getValue(big)
                val b = tokenSets.getValue(small)
                if (a.isEmpty() || b.isEmpty()) continue
                val jaccard = a.intersect(b).size.toDouble() / a.union(b).size
                if (jaccard < SAME_WORK_SIMILARITY || a == b) continue
                asked++
                if (aiMatcher.sameWork(big.title, small.title, big.mediaKind) == true) absorbed[small] = big
            }
        }
        if (absorbed.isEmpty()) return groups
        TelegramLog.i(
            "index",
            "chatId=$chatId œuvres fusionnées (même série): ${absorbed.size} " +
                absorbed.entries.take(8).joinToString(" | ") { "${TelegramLog.clip(it.key.title, 30)} → ${TelegramLog.clip(it.value.title, 30)}" },
        )
        val extra = absorbed.entries.groupBy({ it.value }, { it.key.fileIds })
        return groups.filterNot { it in absorbed }.map { group ->
            extra[group]?.let { lists -> group.copy(fileIds = group.fileIds + lists.flatten()) } ?: group
        }
    }

    /** Résumé d'un regroupement : compteurs, œuvres non reconnues et plus gros regroupements. */
    private fun logWorks(area: String, chatId: Long, works: List<TelegramWorkEntry>) {
        val recognized = works.count { it.anilistId != null || it.providerId != null }
        val byProvider = works.groupBy { it.provider ?: if (it.anilistId != null) "ANILIST" else "aucun" }
            .mapValues { it.value.size }
        TelegramLog.i(
            area,
            "chatId=$chatId œuvres=${works.size} reconnues=$recognized par_fournisseur=$byProvider " +
                "à_trier=${works.count { it.title == UNSORTED_TITLE }} " +
                "vidéo=${works.count { it.mediaKind == TelegramMediaKind.VIDEO }} " +
                "document=${works.count { it.mediaKind == TelegramMediaKind.DOCUMENT }}",
        )
        works.filter { it.anilistId == null && it.providerId == null }.take(25).forEach {
            TelegramLog.d(
                area,
                "chatId=$chatId non_reconnue: titre=${TelegramLog.clip(it.baseTitle)} S=${it.season} " +
                    "fichiers=${it.fileCount} épisodes=${it.episodeCount} type=${it.mediaKind}",
            )
        }
        works.sortedByDescending { it.fileCount }.take(5).forEach {
            TelegramLog.d(
                area,
                "chatId=$chatId gros_regroupement: titre=${TelegramLog.clip(it.title)} S=${it.season} " +
                    "fichiers=${it.fileCount} épisodes=${it.episodeCount}",
            )
        }
    }

    private fun TelegramWorkEntry.toResolved() = TelegramResolvedWork(
        query = baseTitle,
        anilistId = anilistId,
        providerId = providerId,
        provider = provider,
        title = title,
        coverUrl = coverUrl,
        description = description,
        genres = genres,
        year = year,
        totalEpisodes = totalEpisodes,
        status = status,
        score = matchScore,
        candidates = candidates,
        resolvedAt = 1L,
    )

    /**
     * Reconnaissance en arrière-plan : cherche AniList puis les fournisseurs de
     * secours pour les œuvres encore inconnues, puis regroupe le canal.
     * Retourne le nombre d'œuvres nouvellement reconnues.
     */
    private val probedChats = mutableSetOf<Long>()

    /**
     * Diagnostic, une fois par canal et par lancement : décrit les messages autour de trois
     * fichiers de « À trier » (début, milieu, fin) pour voir où se trouve le nom de l'œuvre.
     */
    private suspend fun probeOrphans(chatId: Long) {
        val index = channel(chatId) ?: return
        val unsortedIds = index.works.filter { it.title == UNSORTED_TITLE }.map { it.id }.toSet()
        if (unsortedIds.isEmpty() || !probedChats.add(chatId)) return
        val orphans = index.files.filter { it.workId in unsortedIds }.sortedBy { it.messageId }
        if (orphans.size < 20) return
        val picks = listOf(orphans.first(), orphans[orphans.size / 2], orphans.last()).distinctBy { it.messageId }
        picks.forEach { file ->
            runCatching {
                withTimeoutOrNull(20_000L) { scraper.describeAround(chatId, file.messageId) }
            }.onSuccess { lines ->
                TelegramLog.i("probe", "chatId=$chatId autour de ${TelegramLog.clip(file.fileName)} (${orphans.size} orphelins)")
                lines?.forEach { TelegramLog.i("probe", "chatId=$chatId $it") }
            }.onFailure {
                TelegramLog.w("probe", "chatId=$chatId sonde impossible: ${it::class.java.simpleName}: ${it.message}")
            }
        }
    }

    suspend fun recognizePending(chatId: Long, kind: TelegramMediaKind? = null): Int = withContext(Dispatchers.IO) {
        if (channel(chatId)?.crawlVersion == TelegramTimelineIndexer.CRAWL_VERSION) {
            _syncState.value = TelegramSyncState.Syncing(
                chatId = chatId,
                title = channel(chatId)?.title.orEmpty(),
                current = 0,
                total = 1,
                phase = "Lecture des annonces",
            )
            runCatching { timeline.aiPass(chatId) { block -> mutex.withLock { block() } } }
                .onFailure {
                    currentCoroutineContext().ensureActive()
                    TelegramLog.w("recognize", "chatId=$chatId passe IA impossible: ${it::class.java.simpleName}: ${it.message}")
                }
        } else {
            runCatching { probeOrphans(chatId) }
        }
        val index = channel(chatId) ?: run {
            TelegramLog.w("recognize", "chatId=$chatId aucun index, rien à reconnaître")
            return@withContext 0
        }
        val pending = index.works.filter {
            it.anilistId == null && it.providerId == null && it.title != UNSORTED_TITLE &&
                (kind == null || it.mediaKind == kind)
        }
        TelegramLog.i(
            "recognize",
            "chatId=$chatId ${TelegramLog.clip(index.title)}: œuvres=${index.works.size} " +
                "à_reconnaître=${pending.size} déjà_reconnues=${index.works.count { it.anilistId != null || it.providerId != null }} " +
                "à_trier=${index.works.count { it.title == UNSORTED_TITLE }}",
        )
        if (pending.isEmpty()) return@withContext 0

        val forced = preferences.forcedWork(chatId)
        // Plusieurs œuvres à la fois : AniList reste à son rythme (file commune du résolveur), Kitsu,
        // Wikipédia et l'IA travaillent pendant ce temps. Avant : une œuvre après l'autre, ~10 s chacune.
        val passStart = System.nanoTime()
        val done = java.util.concurrent.atomic.AtomicInteger()
        val found = java.util.concurrent.atomic.AtomicInteger()
        // Ce qui est trouvé arrive sur les fiches par paliers, et même si la passe est coupée en route :
        // avant, tout attendait la fin, et une passe interrompue ne laissait rien à l'écran.
        val applied = java.util.concurrent.atomic.AtomicInteger()
        val applyGate = Mutex()
        suspend fun applyFound(reason: String, minimum: Int = 1) {
            applyGate.withLock {
                val now = found.get()
                // Deux tâches peuvent franchir le palier ensemble : la seconde n'a plus rien à faire.
                if (now - applied.get() < minimum) return
                TelegramLog.timed("recognize", "chatId=$chatId fiches mises à jour ($reason, reconnues=$now)") {
                    resolver.flushCache()
                    rebuildChannel(chatId)
                }
                applied.set(now)
                // L'écran ouvert recharge ses fiches sur cette phase.
                _syncState.value = TelegramSyncState.Syncing(
                    chatId = chatId,
                    title = index.title,
                    current = done.get(),
                    total = pending.size,
                    phase = PHASE_WORKS_UPDATED,
                )
            }
        }
        var finished = false
        try {
            coroutineScope {
                val gate = Semaphore(RECOGNITION_CONCURRENCY)
                pending.map { work ->
                    async {
                        gate.withPermit {
                            recognizeOne(chatId, index.title, work, forced, pending.size, done, found)
                            if (found.get() - applied.get() >= RECOGNITION_APPLY_EVERY) applyFound("palier", RECOGNITION_APPLY_EVERY)
                        }
                    }
                }.awaitAll()
            }
            finished = true
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) {
                resolver.flushCache()
                TelegramLog.i(
                    "recognize",
                    "chatId=$chatId passe de reconnaissance ${if (finished) "finie" else "INTERROMPUE"} : " +
                        "${done.get()}/${pending.size} œuvres en ${(System.nanoTime() - passStart) / 1_000_000_000} s " +
                        "(${RECOGNITION_CONCURRENCY} à la fois), reconnues=${found.get()}",
                )
                applyFound(if (finished) "fin" else "interruption")
            }
        }
        val recognized = found.get()
        TelegramLog.i("recognize", "chatId=$chatId terminé: reconnues=$recognized/${pending.size}")
        recognized
    }

    private suspend fun recognizeOne(
        chatId: Long,
        channelTitle: String,
        work: TelegramWorkEntry,
        forced: String?,
        total: Int,
        done: java.util.concurrent.atomic.AtomicInteger,
        found: java.util.concurrent.atomic.AtomicInteger,
    ) {
        val workStart = System.nanoTime()
        val outcome = runCatching {
            // Le titre principal d'abord, puis les autres titres sous lesquels le canal l'annonce.
            var best: TelegramResolvedWork? = null
            for (query in (listOf(work.baseTitle) + work.aliases).distinct().take(MAX_RECOGNITION_TITLES)) {
                val attempt = resolver.resolve(
                    title = query,
                    season = work.season,
                    kind = work.mediaKind,
                    forcedTitle = forced,
                    patient = true,
                )
                if (best == null || attempt.anilistId != null || attempt.providerId != null) best = attempt
                if (attempt.anilistId != null || attempt.providerId != null || attempt.failed) break
            }
            best
        }
        outcome.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        val result = outcome.getOrNull()
        val ok = result != null && (result.anilistId != null || result.providerId != null)
        if (ok) found.incrementAndGet()
        val n = done.incrementAndGet()
        _syncState.value = TelegramSyncState.Syncing(
            chatId = chatId,
            title = channelTitle,
            current = n,
            total = total,
            phase = "Reconnaissance des œuvres",
        )
        TelegramLog.i(
            "recognize",
            "chatId=$chatId ($n/$total) titre=${TelegramLog.clip(work.baseTitle)} S=${work.season} " +
                "type=${work.mediaKind} fichiers=${work.fileCount} → " +
                when {
                    outcome.isFailure -> "EXCEPTION ${outcome.exceptionOrNull()?.let { it::class.java.simpleName + ": " + it.message }}"
                    result == null -> "null"
                    ok -> "RECONNU via ${result.provider ?: "?"} id=${result.anilistId ?: result.providerId} " +
                        "titre=${TelegramLog.clip(result.title)} score=${"%.2f".format(result.score)}"
                    result.failed -> "ÉCHEC RÉSEAU (nouvelle tentative plus tard)"
                    else -> "NON RECONNU meilleurs_candidats=${result.candidates.take(3).joinToString { c -> TelegramLog.clip(c.title, 40) + "@" + "%.2f".format(c.score) }}"
                } + " (${(System.nanoTime() - workStart) / 1_000_000} ms)",
        )
    }

    private data class GroupedWork(
        val title: String,
        val season: Int?,
        val mediaKind: TelegramMediaKind,
        val fileIds: List<Int>,
        val metadata: TelegramResolvedWork,
    )

    private fun workId(chatId: Long, title: String, season: Int?): String {
        return "$chatId:${TelegramTitleParser.slug(title)}:${season ?: 0}"
    }

    companion object {
        /** Œuvres reconnues en même temps (AniList garde son propre rythme). */
        private const val RECOGNITION_CONCURRENCY = 4

        const val PHASE_WORKS_UPDATED = "Fiches mises à jour"

        /** Les fiches sont mises à jour toutes les N œuvres reconnues, sans attendre la fin. */
        private const val RECOGNITION_APPLY_EVERY = 50

        /** Budget de rétro-remplissage par synchronisation. */
        const val BACKFILL_MESSAGE_LIMIT = 5000
        const val INCREMENTAL_MESSAGE_LIMIT = 2000

        /** Une série doit compter au moins autant de fichiers pour accueillir des chapitres titrés. */
        const val PARENT_MIN_FILES = 3

        /** Questions au modèle sur les chapitres titrés, au plus, par construction d'index. */
        const val MAX_CHAPTER_QUESTIONS = 40

        /** Questions « même série ? » au plus par construction d'index, et ressemblance minimale des titres. */
        const val MAX_SAME_WORK_QUESTIONS = 30

        /** Au-delà, l'analyse d'un titre ou d'une annonce est signalée dans le journal avec son texte. */
        const val SLOW_PARSE_MS = 200L

        /** Seul le début de la ligne d'une annonce porte le titre. */
        const val ANNOUNCEMENT_MAX_CHARS = 200

        /** Temps maximal passé à interroger le modèle pendant une construction d'index. */
        const val AI_BUDGET_MS = 60_000L
        const val SAME_WORK_SIMILARITY = 0.5

        /** « Saison 2 », « Part 3 », « 2 », « II » : une suite, pas un titre de chapitre. */
        val SEQUEL_REMAINDER = Regex("""(?i)^(?:(?:saison|season|part|partie|arc|s)\s*)?\d{1,2}$|^(?:ii|iii|iv|v|vi)$""")

        /** Version du parcours filtré : un index plus ancien est relu depuis zéro. */
        const val CRAWL_VERSION = 1

        /** Messages lus par type et par appel ; la suite reprend au curseur à l'appel suivant. */
        const val CRAWL_CHUNK = 6000

        /** Plafond de la lecture des nouveautés par type (au-delà, l'historique prend le relais). */
        const val RECENT_LIMIT = 5000

        /** Temps maximal passé d'affilée sur un canal avant de rendre la main (la reprise est exacte). */
        const val CHANNEL_BUDGET_MS = 35L * 60_000L

        /** À incrémenter dès que le parseur ou le regroupement change. */
        const val INDEX_VERSION = 23

        /** Annonces gardées par canal, et marge de relecture autour des fichiers orphelins. */
        const val MAX_CONTEXTS = 10000
        const val CONTEXT_MARGIN_MESSAGES = 60L
        const val CONTEXT_MAX_PAGES = 150

        /** Dernière version nécessitant une reconstruction complète des fichiers. */
        const val LEGACY_REBUILD_VERSION = 23

        /** Garde-fou d'un appel de synchro (la lecture chronologique s'arrête d'elle-même avant). */
        const val SYNC_TIMEOUT_MS = 15L * 60_000L

        /** Lecture chronologique : temps par appel en fond, et pour une synchro rapide (ouverture d'un canal). */
        const val TIMELINE_BUDGET_MS = 10L * 60_000L
        const val QUICK_BUDGET_MS = 60_000L

        /** Titres essayés au plus pour reconnaître une œuvre (principal puis autres titres annoncés). */
        const val MAX_RECOGNITION_TITLES = 3

        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts", "m2ts")
        val DOC_EXTENSIONS = setOf("cbz", "zip", "pdf", "epub", "rar", "7z", "cbr")
        val DOC_MIME_TYPES = setOf(
            "application/pdf",
            "application/zip",
            "application/x-cbz",
            "application/vnd.comicbook+zip",
            "application/epub+zip",
        )
    }
}

data class TelegramSyncSummary(
    val channel: TelegramChannelIndex,
    val newFiles: Int,
    val newEpisodes: Int,
    val newWorks: List<String>,
    val messagesScanned: Int = 0,
    val historyComplete: Boolean = false,
)

sealed interface TelegramSyncState {
    data object Idle : TelegramSyncState

    data class Syncing(
        val chatId: Long,
        val title: String,
        val current: Int,
        val total: Int,
        /** Étape en cours, affichée sous la barre de progression. */
        val phase: String = "",
        /** Fichiers lus pour le canal en cours. */
        val messages: Int = 0,
        /** Fichiers que Telegram annonce pour ce canal (approximatif), 0 = inconnu. */
        val expected: Int = 0,
        /** Lecture chronologique : date (secondes) du dernier message lu, du premier et du dernier du canal. */
        val readUntilDate: Long = 0L,
        val firstDate: Long = 0L,
        val lastDate: Long = 0L,
    ) : TelegramSyncState {
        val progress: Float
            get() = if (total <= 0) 0f else (current.toFloat() / total).coerceIn(0f, 1f)
    }

    data class Error(val message: String) : TelegramSyncState
}

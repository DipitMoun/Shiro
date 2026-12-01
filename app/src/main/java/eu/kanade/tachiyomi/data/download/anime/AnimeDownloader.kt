package eu.kanade.tachiyomi.data.download.anime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import aniyomi.core.common.torrent.TorrentPreferences
import aniyomi.core.common.torrent.TorrentServerApi
import aniyomi.core.common.torrent.TorrentServerUtils
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.Level
import com.arthenica.ffmpegkit.LogCallback
import com.arthenica.ffmpegkit.LogRedirectionStrategy
import com.arthenica.ffmpegkit.StatisticsCallback
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.UnmeteredSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.model.Track
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.data.library.anime.AnimeLibraryUpdateNotifier
import eu.kanade.tachiyomi.data.media.EpisodeMediaValidator
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeSource
import eu.kanade.tachiyomi.data.multisource.MultiSourceDebugLog
import eu.kanade.tachiyomi.network.NetworkHelper
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import eu.kanade.tachiyomi.data.multisource.MultiSourceDownloadChoiceStore
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.data.telegram.TelegramUrls
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramAuthManager
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramDownloadState
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramDownloader
import eu.kanade.tachiyomi.data.torrent.service.TorrentServerService
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import eu.kanade.tachiyomi.ui.player.loader.EpisodeLoader
import eu.kanade.tachiyomi.ui.player.loader.HosterLoader
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.toFFmpegString
import eu.kanade.tachiyomi.util.system.copyToClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.extension
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.i18n.aniyomi.AYMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * This class is the one in charge of downloading episodes.
 *
 * Its queue contains the list of episodes to download. In order to download them, the downloader
 * subscription must be running and the list of episodes must be sent to them by [downloaderJob].
 *
 * The queue manipulation must be done in one thread (currently the main thread) to avoid unexpected
 * behavior, but it's safe to read it from multiple threads.
 */
class AnimeDownloader(
    private val context: Context,
    private val provider: AnimeDownloadProvider,
    private val cache: AnimeDownloadCache,
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val torrentServerApi: TorrentServerApi = Injekt.get(),
    private val torrentServerUtils: TorrentServerUtils = Injekt.get(),
    private val torrentPreferences: TorrentPreferences = Injekt.get(),
    private val networkHelper: NetworkHelper = Injekt.get(),
) {
    /**
     * Store for persisting downloads across restarts.
     */
    private val store = AnimeDownloadStore(context)

    /**
     * Queue where active downloads are kept.
     */
    private val _queueState = MutableStateFlow<List<AnimeDownload>>(emptyList())
    val queueState = _queueState.asStateFlow()

    /**
     * Notifier for the downloader state and progress.
     */
    private val notifier by lazy { AnimeDownloadNotifier(context) }

    /**
     * Coroutine scope used for download job scheduling
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Job object for download queue management
     */
    private var downloaderJob: Job? = null

    /**
     * Preference for user's choice of external downloader
     */
    private val preferences: DownloadPreferences by injectLazy()

    /**
     * Whether the downloader is running.
     */
    val isRunning: Boolean
        get() = downloaderJob?.isActive ?: false

    init {
        scope.launch {
            val episodes = async { store.restore() }
            addAllToQueue(episodes.await())
        }
    }

    /**
     * Starts the downloader. It doesn't do anything if it's already running or there isn't anything
     * to download.
     *
     * @return true if the downloader is started, false otherwise.
     */
    fun start(): Boolean {
        if (isRunning || queueState.value.isEmpty()) {
            return false
        }

        val pending = queueState.value.filter { it.status != AnimeDownload.State.DOWNLOADED }
        pending.forEach { if (it.status != AnimeDownload.State.QUEUE) it.status = AnimeDownload.State.QUEUE }

        launchDownloaderJob()

        return pending.isNotEmpty()
    }

    /**
     * Stops the downloader.
     */
    fun stop(reason: String? = null) {
        cancelDownloaderJob()
        queueState.value
            .filter { it.status == AnimeDownload.State.DOWNLOADING }
            .forEach { it.status = AnimeDownload.State.ERROR }

        if (reason != null) {
            notifier.onWarning(reason)
            return
        }

        if (queueState.value.isNotEmpty()) {
            notifier.onPaused()
        } else {
            notifier.onComplete()
        }

        AnimeDownloadJob.stop(context)
    }

    /**
     * Pauses the downloader
     */
    fun pause() {
        cancelDownloaderJob()
        queueState.value
            .filter { it.status == AnimeDownload.State.DOWNLOADING }
            .forEach { it.status = AnimeDownload.State.QUEUE }
    }

    /**
     * Removes everything from the queue.
     */
    fun clearQueue() {
        cancelDownloaderJob()

        internalClearQueue()
        notifier.dismissProgress()
    }

    /**
     * Prepares the jobs to start downloading.
     */
    private fun launchDownloaderJob() {
        if (isRunning) return

        downloaderJob = scope.launch {
            val activeDownloadsFlow = queueState.transformLatest { queue ->
                while (true) {
                    val activeDownloads = queue.asSequence()
                        .filter {
                            it.status.value <= AnimeDownload.State.DOWNLOADING.value
                        } // Ignore completed downloads, leave them in the queue
                        .groupBy { it.source }
                        .toList().take(3) // Concurrently download from 5 different sources
                        .map { (_, downloads) -> downloads.first() }
                    emit(activeDownloads)

                    if (activeDownloads.isEmpty()) break

                    // Suspend until a download enters the ERROR state
                    val activeDownloadsErroredFlow =
                        combine(activeDownloads.map(AnimeDownload::statusFlow)) { states ->
                            states.contains(AnimeDownload.State.ERROR)
                        }.filter { it }
                    activeDownloadsErroredFlow.first()
                }

                if (areAllAnimeDownloadsFinished()) stop()
            }.distinctUntilChanged()

            // Use supervisorScope to cancel child jobs when the downloader job is cancelled
            supervisorScope {
                val downloadJobs = mutableMapOf<AnimeDownload, Job>()

                activeDownloadsFlow.collectLatest { activeDownloads ->
                    val downloadJobsToStop = downloadJobs.filter { it.key !in activeDownloads }
                    downloadJobsToStop.forEach { (download, job) ->
                        job.cancel()
                        downloadJobs.remove(download)
                    }

                    val downloadsToStart = activeDownloads.filter { it !in downloadJobs }
                    downloadsToStart.forEach { download ->
                        downloadJobs[download] = launchDownloadJob(download)
                    }
                }
            }
        }
    }

    /**
     * Launch the job responsible for download a single video
     */
    private fun CoroutineScope.launchDownloadJob(download: AnimeDownload) = launchIO {
        // This try-catch manages the job cancellation
        try {
            downloadEpisode(download)

            // Remove successful download from queue
            if (download.status == AnimeDownload.State.DOWNLOADED) {
                removeFromQueue(download)
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e)
            notifier.onError(e.message)
            stop()
        }
    }

    /**
     * Destroys the downloader subscriptions.
     */
    private fun cancelDownloaderJob() {
        downloaderJob?.cancel()
        downloaderJob = null
    }

    /**
     * Creates a download object for every episode and adds them to the downloads queue.
     *
     * @param anime the anime of the episodes to download.
     * @param episodes the list of episodes to download.
     * @param autoStart whether to start the downloader after enqueing the episodes.
     */
    fun queueEpisodes(
        anime: Anime,
        episodes: List<Episode>,
        autoStart: Boolean,
        changeDownloader: Boolean = false,
        video: Video? = null,
    ) {
        if (episodes.isEmpty()) return

        val source = sourceManager.get(anime.source)
        if (source == null) {
            logcat(LogPriority.ERROR) {
                "AnimeDownloader: source ${anime.source} introuvable pour ${anime.title}"
            }
            return
        }
        val wasEmpty = queueState.value.isEmpty()

        val episodesToQueue = episodes.asSequence()
            // Filter out those already downloaded.
            .filter { provider.findEpisodeDir(it.name, it.scanlator, anime.title, source) == null }
            // Add episodes to queue from the start.
            .sortedByDescending { it.sourceOrder }
            // Filter out those already enqueued.
            .filter { episode -> queueState.value.none { it.episode.id == episode.id } }
            // Create a download for each one.
            .map { AnimeDownload(source, anime, it, changeDownloader, video) }
            .toList()

        if (episodesToQueue.isNotEmpty()) {
            addAllToQueue(episodesToQueue)

            // Start downloader if needed. A new request should also restart a
            // queue that was stopped or paused, not only an empty one.
            if (autoStart && (wasEmpty || !isRunning)) {
                val queuedDownloads =
                    queueState.value.count { it: AnimeDownload -> it.source !is UnmeteredSource }
                val maxDownloadsFromSource = queueState.value
                    .groupBy { it.source }
                    .filterKeys { it !is UnmeteredSource }
                    .maxOfOrNull { it.value.size }
                    ?: 0
                // TODO: show warnings in stable
                if (
                    queuedDownloads > DOWNLOADS_QUEUED_WARNING_THRESHOLD ||
                    maxDownloadsFromSource > EPISODES_PER_SOURCE_QUEUE_WARNING_THRESHOLD
                ) {
                    notifier.onWarning(
                        context.stringResource(AYMR.strings.download_queue_size_warning),
                        WARNING_NOTIF_TIMEOUT_MS,
                        NotificationHandler.openUrl(
                            context,
                            AnimeLibraryUpdateNotifier.HELP_WARNING_URL,
                        ),
                    )
                }
                AnimeDownloadJob.start(context)
            }
        }
    }

    /**
     * Download the video associated with download object
     *
     * @param download the episode to be downloaded.
     */
    private suspend fun downloadEpisode(download: AnimeDownload) {
        val animeDir = provider.getAnimeDir(download.anime.title, download.source)

        val availSpace = DiskUtil.getAvailableStorageSpace(animeDir)
        if (availSpace != -1L && availSpace < MIN_DISK_SPACE) {
            download.status = AnimeDownload.State.ERROR
            notifier.onError(
                context.stringResource(AYMR.strings.download_insufficient_space),
                download.episode.name,
                download.anime.title,
                download.anime.id,
            )
            return
        }

        val episodeDirname = provider.getEpisodeDirName(download.episode.name, download.episode.scanlator)
        val tmpDir = animeDir.createDirectory(episodeDirname + TMP_DIR_SUFFIX)!!

        try {
            var candidates: VideoCandidates? = null
            if (download.video == null) {
                // Pull video from network and add them to download object
                val hosters = EpisodeLoader.getHosters(download.episode, download.anime, download.source)
                if (hosters.isEmpty()) {
                    throw Exception(context.stringResource(AYMR.strings.video_list_empty_error))
                }
                // Grouped downloads of a multi-source work follow the source and quality the
                // user picked once for the series, then fall back to the automatic choice.
                val chosenVideo = if (download.source is MultiSourceAnimeSource) {
                    runCatching {
                        Injekt.get<MultiSourceDownloadChoiceStore>()
                            .pickVideo(download.anime.url, download.source, hosters)
                    }.getOrNull()
                } else {
                    null
                }
                val bestVideo = chosenVideo
                    ?: HosterLoader.getBestVideo(download.source, hosters)
                    ?: throw Exception(context.stringResource(AYMR.strings.video_list_empty_error))
                download.video = bestVideo
                candidates = VideoCandidates(download.source, hosters)
            }

            // A hoster that is stuck, too slow or rejected is left for the next one of the episode.
            val triedUrls = mutableSetOf<String>()
            val failedHosts = mutableSetOf<String>()
            var failure: Throwable? = null
            var succeeded = false
            for (attempt in 1..MAX_HOSTER_ATTEMPTS) {
                val video = download.video ?: break
                triedUrls += video.videoUrl
                val lastChance = attempt == MAX_HOSTER_ATTEMPTS
                val watched = preferences.useExternalDownloader().get() == download.changeDownloader &&
                    video.videoUrl.startsWith("http") &&
                    !video.videoUrl.startsWith("http://localhost") &&
                    !video.videoUrl.startsWith("http://127.0.0.1")
                failure = withIOContext {
                    downloadWithWatchdog(download, tmpDir, watched, allowSlowCut = candidates != null && !lastChance)
                }
                if (failure == null && isDownloadSuccessful(download, tmpDir)) {
                    succeeded = true
                    break
                }
                if (failure == null) {
                    failure = Exception("Épisode rejeté : fichier inférieur à 50 Mo ou média non valide.")
                }
                tmpDir.listFiles()?.forEach { it.delete() }
                MultiSourceDebugLog.log(
                    "download",
                    "hébergeur écarté (${failure.message}) ${download.anime.title} / ${download.episode.name} url=${video.videoUrl}",
                )
                hostOf(video.videoUrl)?.let { failedHosts += it }
                val next = candidates?.next(failedHosts, triedUrls) ?: break
                download.video = next
                download.progress = 0
                download.downloadedBytes = 0
                download.totalBytes = 0
            }

            if (!succeeded) {
                tmpDir.listFiles()?.forEach { it.delete() }
                if (candidates != null) download.video = null // a retry looks the hosters up again
                download.status = AnimeDownload.State.ERROR
                notifier.onError(
                    failure?.message ?: "Téléchargement impossible",
                    download.episode.name,
                    download.anime.title,
                    download.anime.id,
                )
                return
            }

            val filename = DiskUtil.buildValidFilename("${download.anime.title} - ${download.episode.name}")
            tmpDir.findFile("${filename}_tmp.mkv")?.delete()
            tmpDir.renameTo(episodeDirname)

            cache.addEpisode(episodeDirname, animeDir, download.anime)

            DiskUtil.createNoMediaFile(tmpDir, context)

            download.status = AnimeDownload.State.DOWNLOADED
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            // If the video threw, it will resume here
            MultiSourceDebugLog.log(
                "download",
                "échec ${download.anime.title} / ${download.episode.name} " +
                    "url=${download.video?.videoUrl}",
                error,
            )
            logcat(LogPriority.ERROR, error)
            download.status = AnimeDownload.State.ERROR
            notifier.onError(
                error.message,
                download.episode.name,
                download.anime.title,
                download.anime.id,
            )
        }
    }

    /**
     * Gets the video file if already downloaded, otherwise downloads it
     *
     * @param download the download of the video.
     * @param tmpDir the temporary directory of the download.
     */
    private suspend fun getOrDownloadVideoFile(
        download: AnimeDownload,
        tmpDir: UniFile,
    ): Throwable? {
        val video = download.video!!

        video.status = Video.State.LOAD_VIDEO

        var progressJob: Job? = null
        var httpServer: HttpServer? = null

        // Get filename from download info
        val filename = DiskUtil.buildValidFilename(download.episode.name)

        // Delete temp file if it exists
        tmpDir.findFile("$filename.tmp")?.delete()

        // Try to find the video file
        val videoFile = tmpDir.listFiles()?.firstOrNull { it.name!!.startsWith("$filename.mkv") }

        try {
            // If the video is already downloaded, do nothing. Otherwise download from network
            val file = when {
                videoFile != null -> videoFile
                else -> {
                    notifier.onProgressChange(download)

                    download.status = AnimeDownload.State.DOWNLOADING
                    download.progress = 0

                    // If videoFile is not existing then download it
                    if (preferences.useExternalDownloader().get() == download.changeDownloader) {
                        progressJob = scope.launch {
                            while (download.status == AnimeDownload.State.DOWNLOADING) {
                                delay(50)
                                notifier.onProgressChange(download)
                            }
                        }

                        // Start and set http server if needed
                        if (video.usesHttpServer()) {
                            val httpSource = download.source as? AnimeHttpSource
                                ?: throw Exception("Serveur HTTP indisponible pour cette source")
                            httpServer = httpSource.createHttpServer()
                            httpServer?.start()
                            download.video = download.video?.copyHttpServer(httpServer?.listeningPort ?: 0)
                        }

                        downloadVideo(download, tmpDir, filename)
                    } else {
                        if (download.video!!.usesHttpServer()) {
                            if (download.source !is AnimeHttpSource) {
                                throw Exception("Serveur HTTP indisponible pour cette source")
                            }
                            val (success, port) = MainActivity.startHttpServerService(context, download.source.id)
                            if (!success) throw Exception("Failed to start server")
                            download.video = download.video!!.copyHttpServer(port)
                        }

                        val betterFileName = DiskUtil.buildValidFilename(
                            "${download.anime.title} - ${download.episode.name}",
                        )
                        downloadVideoExternal(
                            video = download.video!!,
                            source = download.source,
                            tmpDir = tmpDir,
                            filename = betterFileName,
                        )
                    }
                }
            }

            video.videoUrl = file.uri.path ?: ""
            download.progress = 100
            video.status = Video.State.READY
            httpServer?.stop()
            progressJob?.cancel()
            return null
        } catch (e: Exception) {
            httpServer?.stop()
            if (e is CancellationException) throw e
            video.status = Video.State.ERROR
            progressJob?.cancel()
            return e
        }
    }

    /**
     * Define a retry routine in order to accommodate some errors that can be raised
     *
     * @param download the download reference
     * @param tmpDir the directory where placing the file
     * @param filename the name to give to download file
     */
    private suspend fun downloadVideo(
        download: AnimeDownload,
        tmpDir: UniFile,
        filename: String,
    ): UniFile {
        TelegramUrls.parseFile(download.video?.videoUrl)?.let { ref ->
            return downloadTelegramVideo(download, tmpDir, filename, ref)
        }

        return flow {
            tmpDir.findFile("$filename.tmp")?.delete()
            val videoFile = tmpDir.createFile("$filename.tmp")!!
            try {
                if (torrentPreferences.torrServerEnable().get() && isTorrent(download.video)) {
                    torrentDownload(download, tmpDir, videoFile, filename)
                } else {
                    downloadStream(download, tmpDir, videoFile, filename)
                }
            } catch (e: Exception) {
                videoFile.delete()
                throw e
            }

            emit(videoFile)
        }
            // Retry 3 times, waiting 2, 4 and 8 seconds between attempts.
            .retryWhen { _, attempt ->
                if (attempt < 3) {
                    delay((2L shl attempt.toInt()) * 1000)
                    true
                } else {
                    false
                }
            }
            .flowOn(Dispatchers.IO)
            .first()
    }

    /**
     * Téléchargement Telegram : le fichier est d'abord récupéré par TDLib, puis
     * copié vers le dossier temporaire de l'épisode. Aucun streaming.
     */
    private suspend fun downloadTelegramVideo(
        download: AnimeDownload,
        tmpDir: UniFile,
        filename: String,
        ref: TelegramUrls.FileRef,
    ): UniFile = withContext(Dispatchers.IO) {
        val downloader: TelegramDownloader = Injekt.get()
        val authManager: TelegramAuthManager = Injekt.get()

        tmpDir.findFile("$filename.tmp")?.delete()
        val tmpFile = tmpDir.createFile("$filename.tmp")
            ?: throw IOException("Impossible de créer le fichier temporaire Telegram")

        // Le fileId TDLib peut changer entre deux sessions : on le résout à
        // partir du message, qui est stable, pour ne jamais lire un autre post.
        val fileId = if (ref.messageId > 0L && ref.chatId != null) {
            downloader.resolveFileId(ref.chatId, ref.messageId) ?: ref.fileId
        } else {
            ref.fileId
        }

        try {
            downloader.downloadToCache(fileId, ref.sizeBytes).collect { state ->
                when (state) {
                    is TelegramDownloadState.Downloading -> {
                        download.progress = (state.fraction * 100).toInt()
                    }
                    is TelegramDownloadState.Completed -> {
                        tmpFile.openOutputStream().use { output ->
                            state.destination.inputStream().use { input ->
                                input.copyTo(output, 1 shl 20)
                            }
                        }
                    }
                    is TelegramDownloadState.Failed -> {
                        throw IOException(state.message, state.cause)
                    }
                    else -> Unit
                }
            }

            val extension = ref.extension?.takeIf { it.isNotBlank() } ?: "mp4"
            val finalName = "$filename.$extension"
            tmpDir.findFile(finalName)?.delete()
            tmpFile.renameTo(finalName)
            val finalFile = tmpDir.findFile(finalName) ?: tmpFile
            // Prefer the TDLib duration when available: it catches 90 s
            // high-bitrate videos that exceed 50 MB. Fall back to size
            // only for legacy FileRef entries without duration.
            val tooShort = EpisodeMediaValidator.isTooShort(ref.durationSeconds, finalFile.length())
            if (tooShort) {
                finalFile.delete()
                throw IOException(
                    "Vidéo Telegram trop courte " +
                        "(${ref.durationSeconds ?: "?"}s < ${EpisodeMediaValidator.MIN_EPISODE_SECONDS}s)",
                )
            }
            finalFile
        } catch (e: Throwable) {
            tmpFile.delete()
            throw e
        } finally {
            authManager.deleteFile(fileId)
        }
    }

    /**
     * Runs the download of the current video and watches it: no data for a while, or a speed too
     * low to ever finish, ends the attempt with an error so the next hoster can be tried. Returns
     * the failure, or null when the file was downloaded.
     */
    private suspend fun downloadWithWatchdog(
        download: AnimeDownload,
        tmpDir: UniFile,
        watch: Boolean,
        allowSlowCut: Boolean,
    ): Throwable? = coroutineScope {
        var verdict: String? = null
        val work = async { getOrDownloadVideoFile(download, tmpDir) }
        val guard = if (!watch) {
            null
        } else {
            launch {
                val startedAt = android.os.SystemClock.elapsedRealtime()
                var lastSignal = -1L to -1
                var lastChangeAt = startedAt
                val samples = ArrayDeque<Pair<Long, Long>>()
                while (isActive) {
                    delay(WATCH_STEP_MS)
                    val now = android.os.SystemClock.elapsedRealtime()
                    val bytes = download.downloadedBytes
                    val signal = bytes to download.progress
                    if (signal != lastSignal) {
                        lastSignal = signal
                        lastChangeAt = now
                    }
                    samples.addLast(now to bytes)
                    while (samples.size > 1 && now - samples.first().first > SLOW_WINDOW_MS) samples.removeFirst()
                    if (now - lastChangeAt > STALL_MS) {
                        verdict = "aucune donnée reçue depuis ${STALL_MS / 1000} s"
                        work.cancel()
                        return@launch
                    }
                    // Only the network part counts: the local remux after a parallel fetch is not slow.
                    val onNetwork = download.video?.videoUrl?.startsWith("http") == true
                    val window = now - samples.first().first
                    if (allowSlowCut && onNetwork && now - startedAt >= SLOW_AFTER_MS &&
                        window >= SLOW_WINDOW_MS - 2 * WATCH_STEP_MS &&
                        bytes - samples.first().second < SLOW_MIN_BYTES
                    ) {
                        verdict = "hébergeur trop lent"
                        work.cancel()
                        return@launch
                    }
                }
            }
        }
        try {
            work.await()
        } catch (e: CancellationException) {
            val reason = verdict
            if (reason != null && isActive) IllegalStateException(reason) else throw e
        } finally {
            guard?.cancel()
        }
    }

    /** The other videos of the episode, for when the one being downloaded fails. */
    private class VideoCandidates(private val source: AnimeSource, private val hosters: List<Hoster>) {
        private var pending: ArrayDeque<Video>? = null

        suspend fun next(failedHosts: Set<String>, tried: Set<String>): Video? {
            val queue = pending ?: load().also { pending = it }
            var resolutions = 0
            while (queue.isNotEmpty() && resolutions < MAX_RESOLUTIONS) {
                val video = queue.removeFirst()
                if (video.videoUrl.isNotBlank() && hostOf(video.videoUrl) in failedHosts) continue
                resolutions++
                val resolved = HosterLoader.getResolvedVideo(source, video) ?: continue
                val url = resolved.videoUrl
                if (url.isBlank() || url in tried || hostOf(url) in failedHosts) continue
                if (!EpisodeMediaValidator.isAcceptableVideoUrl(url)) continue
                return resolved
            }
            return null
        }

        private suspend fun load(): ArrayDeque<Video> {
            val all = hosters.flatMap { hoster ->
                (EpisodeLoader.loadHosterVideos(source, hoster, force = true) as? HosterState.Ready)
                    ?.videoList.orEmpty()
            }
            return ArrayDeque(all.sortedByDescending { it.preferred })
        }
    }

    /**
     * Downloads over several connections when the stream allows it, then lets ffmpeg remux the
     * local result. Any problem on that path falls back to the plain ffmpeg download, so the
     * parallel download can only make things faster, never worse.
     */
    private suspend fun downloadStream(
        download: AnimeDownload,
        tmpDir: UniFile,
        videoFile: UniFile,
        filename: String,
    ) {
        val video = download.video!!
        val kind = parallelKind(video)
        if (kind == null) {
            ffmpegDownload(download, tmpDir, videoFile, filename)
            return
        }

        val root = File(context.cacheDir, PARALLEL_DIR)
        // A previous attempt for another URL of the same episode would only waste space.
        root.listFiles()
            ?.filter { it.name.startsWith("${download.episode.id}-") }
            ?.forEach { it.deleteRecursively() }
        val workDir = File(root, "${download.episode.id}-${video.videoUrl.hashCode()}")

        try {
            root.mkdirs()
            if (root.usableSpace < PARALLEL_MIN_FREE_BYTES) {
                throw IOException("not enough internal space for a parallel download")
            }
            val headers = video.headers ?: (download.source as? AnimeHttpSource)?.headers ?: Headers.headersOf()
            val parallel = ParallelDownloader(networkHelper.client)
            val onProgress = { p: ParallelDownloader.Progress ->
                download.downloadedBytes = p.bytes
                download.totalBytes = p.estimatedTotalBytes
                download.progress = (p.fraction * PARALLEL_PHASE_PERCENT).toInt()
            }
            val local = when (kind) {
                ParallelKind.HLS -> parallel.downloadHls(video.videoUrl, headers, video.resolution, workDir, onProgress)
                ParallelKind.FILE -> parallel.downloadFile(video.videoUrl, headers, workDir, onProgress)
            }

            MultiSourceDebugLog.log("parallel", "ok ${kind.name} bytes=${download.downloadedBytes} url=${video.videoUrl}")
            download.video = video.copy(videoUrl = local.absolutePath)
            try {
                ffmpegDownload(
                    download,
                    tmpDir,
                    videoFile,
                    filename,
                    progressStart = PARALLEL_PHASE_PERCENT,
                    progressSpan = 100 - PARALLEL_PHASE_PERCENT,
                )
            } finally {
                download.video = video
            }
            workDir.deleteRecursively()
            return
        } catch (e: CancellationException) {
            // Paused or cancelled: the downloaded pieces stay, a resume picks them up.
            throw e
        } catch (e: Exception) {
            MultiSourceDebugLog.log("parallel", "repli sur ffmpeg (${e.javaClass.simpleName}: ${e.message}) url=${video.videoUrl}", e)
            workDir.deleteRecursively()
            download.video = video
            download.downloadedBytes = 0
            download.totalBytes = 0
            download.progress = 0
        }

        ffmpegDownload(download, tmpDir, videoFile, filename)
    }

    private enum class ParallelKind { HLS, FILE }

    /** Which parallel strategy fits [video], or null when it should go straight to ffmpeg. */
    private fun parallelKind(video: Video): ParallelKind? {
        val url = video.videoUrl
        if (!url.startsWith("http")) return null
        // Local servers (torrent, extension proxies) and custom ffmpeg arguments stay untouched.
        if (url.startsWith("http://localhost") || url.startsWith("http://127.0.0.1")) return null
        if (video.ffmpegStreamArgs.isNotEmpty() || video.ffmpegVideoArgs.isNotEmpty()) return null
        return if (url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
            ParallelKind.HLS
        } else {
            ParallelKind.FILE
        }
    }

    private fun isTorrent(video: Video?): Boolean {
        val url = video?.videoUrl ?: return false
        return url.startsWith("magnet") || url.endsWith(".torrent") || url.startsWith(torrentServerApi.hostUrl)
    }

    private suspend fun torrentDownload(
        download: AnimeDownload,
        tmpDir: UniFile,
        videoFile: UniFile,
        filename: String,
    ) {
        val video = download.video!!
        TorrentServerService.start()
        if (video.videoUrl.startsWith(torrentServerApi.hostUrl)) {
            val hash = video.videoUrl.substringAfter("link=").substringBefore("&")
            val index = video.videoUrl.substringAfter("index=").substringBefore("&").toInt()
            val magnet = "magnet:?xt=urn:btih:$hash&index=$index"
            video.videoUrl = magnet
        }
        val currentTorrent = torrentServerApi.addTorrent(video.videoUrl, video.videoTitle, "", "", false)
        var index = 0
        if (video.videoUrl.contains("index=")) {
            index = try {
                video.videoUrl.substringAfter("index=")
                    .substringBefore("&").toInt()
            } catch (_: Exception) {
                0
            }
        }
        val torrentUrl = torrentServerUtils.getTorrentPlayLink(currentTorrent, index)
        video.videoUrl = torrentUrl
        ffmpegDownload(download, tmpDir, videoFile, filename)
    }

    // ffmpeg is always on safe mode
    private suspend fun ffmpegDownload(
        download: AnimeDownload,
        tmpDir: UniFile,
        videoFile: UniFile,
        filename: String,
        // Part of the progress bar this step covers (the parallel fetch takes the first part).
        progressStart: Int = 0,
        progressSpan: Int = 100,
    ) {
        val video = download.video!!

        val ffmpegFilename = { videoFile.uri.toFFmpegString(context) }

        val headerOptions = (video.headers ?: (download.source as? AnimeHttpSource)?.headers)
            ?.joinToString("", "-headers '", "'") {
                "${it.first}: ${it.second}\r\n"
            }
            .orEmpty()

        MultiSourceDebugLog.log(
            "ffmpeg",
            "start url=${video.videoUrl} " +
                "headers=${video.headers?.map { it.first }.orEmpty()}",
        )

        FFmpegKitConfig.setLogRedirectionStrategy(LogRedirectionStrategy.ALWAYS_PRINT_LOGS)
        val ffmpegOptions = getFFmpegOptions(video, headerOptions, ffmpegFilename())
        val ffprobeCommand = { file: String, ffprobeHeaders: String? ->
            FFmpegKitConfig.parseArguments(
                "${ffprobeHeaders?.plus(" ") ?: ""}-v quiet -show_entries " +
                    "format=duration -of default=noprint_wrappers=1:nokey=1 \"$file\"",
            )
        }

        var duration = 0L

        val logCallback = LogCallback { log ->
            if (log.level <= Level.AV_LOG_WARNING) {
                log.message?.let {
                    logcat(LogPriority.ERROR) { it }
                }
            }
        }

        val statCallback = StatisticsCallback { s ->
            val outTime = (s.time / 1000.0).toLong()

            if (progressStart == 0 && s.size > 0) download.downloadedBytes = s.size
            if (duration != 0L && outTime > 0) {
                download.progress = progressStart + (progressSpan * outTime / duration).toInt()
            }
        }

        duration = runCatching { getDuration(ffprobeCommand(video.videoUrl, headerOptions.takeIf { video.videoUrl.startsWith("http") })) }
            .onFailure {
                MultiSourceDebugLog.log("ffmpeg", "ffprobe échoué url=${video.videoUrl}", it)
            }
            .getOrNull()
            ?.toLong()
            ?: 0L

        suspendCancellableCoroutine { continuation ->
            val session = FFmpegKit.executeWithArgumentsAsync(
                ffmpegOptions,
                {
                    if (it.returnCode.isValueSuccess) {
                        tmpDir.findFile("$filename.tmp")?.apply {
                            renameTo("$filename.mkv")
                        }
                        continuation.resume(it)
                    } else {
                        val output = it.output?.take(4_000).orEmpty()
                        MultiSourceDebugLog.log(
                            "ffmpeg",
                            "failed url=${video.videoUrl} output=$output",
                        )
                        continuation.resumeWithException(
                            Exception("FFmpeg : ${output.ifBlank { "échec de conversion" }}"),
                        )
                    }
                },
                logCallback,
                statCallback,
            )
            continuation.invokeOnCancellation {
                session.cancel()
            }
        }
    }

    private fun getFFmpegOptions(video: Video, headerOptions: String, ffmpegFilename: String): Array<String> {
        fun formatInputs(tracks: List<Track>) = tracks.joinToString(" ", postfix = " ") {
            buildList {
                if (it.url.startsWith("http")) {
                    add(headerOptions)
                }
                add("-i")
                add("\"${it.url}\"")
            }.joinToString(" ")
        }

        fun formatMaps(tracks: List<Track>, type: String, offset: Int = 0) = tracks.indices.joinToString(" ") {
            "-map ${it + 1 + offset}:$type"
        }

        fun formatMetadata(tracks: List<Track>, type: String) = tracks.mapIndexed { i, track ->
            "-metadata:s:$type:$i \"title=${track.lang}\""
        }.joinToString(" ")

        val subtitleInputs = formatInputs(video.subtitleTracks)
        val subtitleMaps = formatMaps(video.subtitleTracks, "s")
        val subtitleMetadata = formatMetadata(video.subtitleTracks, "s")

        val audioInputs = formatInputs(video.audioTracks)
        val audioMaps = formatMaps(video.audioTracks, "a", video.subtitleTracks.size)
        val audioMetadata = formatMetadata(video.audioTracks, "a")

        val sourceStreamOptions = video.ffmpegStreamArgs.joinToString(" ") { (key, value) ->
            "-$key \"$value\""
        }
        val sourceVideoOptions = video.ffmpegVideoArgs.joinToString(" ") { (key, value) ->
            "-$key \"$value\""
        }

        val isHls = video.videoUrl
            .substringBefore('?')
            .endsWith(".m3u8", ignoreCase = true)

        val videoInput = buildList {
            if (video.videoUrl.startsWith("http")) {
                add(headerOptions)
            }
            if (isHls) {
                add("-protocol_whitelist file,http,https,tcp,tls,crypto")
                add("-allowed_extensions ALL")
                if (video.videoUrl.startsWith("http")) {
                    add("-reconnect 1 -reconnect_streamed 1 -reconnect_delay_max 5")
                }
            }
            add(sourceStreamOptions)
            add("-i")
            add("\"${video.videoUrl}\"")
        }.joinToString(" ")

        val command = listOf(
            videoInput, subtitleInputs, audioInputs,
            "-map 0:v", audioMaps, "-map 0:a?", subtitleMaps, "-map 0:s? -map 0:t?",
            "-f matroska -c:a copy -c:v copy -c:s copy",
            subtitleMetadata, audioMetadata, sourceVideoOptions,
            "\"$ffmpegFilename\" -y",
        )
            .filter(String::isNotBlank)
            .joinToString(" ")

        return FFmpegKitConfig.parseArguments(command)
    }

    private suspend fun getDuration(ffprobeCommand: Array<String>): Float? {
        return suspendCancellableCoroutine { continuation ->
            val session = FFprobeKit.executeWithArgumentsAsync(ffprobeCommand) {
                if (it.returnCode.isValueSuccess) {
                    continuation.resume(it)
                } else {
                    continuation.resumeWithException(Exception(it.output))
                }
            }
            continuation.invokeOnCancellation { session.cancel() }
        }.output.toFloatOrNull()
    }

    /**
     * Returns the observable which downloads the video with an external downloader.
     *
     * @param video the video to download.
     * @param source the source of the video.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the video.
     */
    private suspend fun downloadVideoExternal(
        video: Video,
        source: AnimeSource,
        tmpDir: UniFile,
        filename: String,
    ): UniFile {
        try {
            val file = tmpDir.createFile("${filename}_tmp.mkv")!!
            withUIContext {
                context.copyToClipboard("Episode download location", tmpDir.filePath!!.substringBeforeLast("_tmp"))
            }

            // TODO: support other file formats!!
            // start download with intent
            val pm = context.packageManager
            val pkgName = preferences.externalDownloaderSelection().get()
            val headers = video.headers ?: (source as? AnimeHttpSource)?.headers
            val intent: Intent
            if (pkgName.isNotEmpty()) {
                intent = pm.getLaunchIntentForPackage(pkgName) ?: throw Exception(
                    "Launch intent not found",
                )
                when {
                    // 1DM
                    pkgName.startsWith("idm.internet.download.manager") -> {
                        val headersMap = headers?.toMap().orEmpty()
                        val bundle = Bundle()
                        for ((key, value) in headersMap) {
                            bundle.putString(key, value)
                        }

                        intent.apply {
                            component = ComponentName(
                                pkgName,
                                "idm.internet.download.manager.Downloader",
                            )
                            action = Intent.ACTION_VIEW
                            data = video.videoUrl.toUri()

                            putExtra("extra_filename", "$filename.mkv")
                            putExtra("extra_headers", bundle)
                        }
                    }
                    // ADM
                    pkgName.startsWith("com.dv.adm") -> {
                        val headersList = headers?.toList().orEmpty()
                        val bundle = Bundle()
                        headersList.forEach { a ->
                            bundle.putString(
                                a.first,
                                a.second.replace("http", "h_ttp"),
                            )
                        }

                        intent.apply {
                            component = ComponentName(pkgName, "$pkgName.AEditor")
                            action = Intent.ACTION_VIEW
                            putExtra(
                                "com.dv.get.ACTION_LIST_ADD",
                                "${video.videoUrl.toUri()}<info>$filename.mkv",
                            )
                            putExtra(
                                "com.dv.get.ACTION_LIST_PATH",
                                tmpDir.filePath!!.substringBeforeLast("_"),
                            )
                            putExtra("android.media.intent.extra.HTTP_HEADERS", bundle)
                        }
                        file.delete()
                        tmpDir.delete()
                        queueState.value.find { anime -> anime.video == video }?.let { download ->
                            download.status = AnimeDownload.State.DOWNLOADED
                            // Delete successful downloads from queue
                            if (download.status == AnimeDownload.State.DOWNLOADED) {
                                // Remove downloaded episode from queue
                                removeFromQueue(download)
                            }
                            if (areAllAnimeDownloadsFinished()) {
                                stop()
                            }
                        }
                    }
                }
            } else {
                intent = Intent(Intent.ACTION_VIEW).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    setDataAndType(video.videoUrl.toUri(), "video/*")
                    putExtra("extra_filename", filename)
                }
            }
            context.startActivity(intent)
            return file
        } catch (e: Exception) {
            tmpDir.findFile("${filename}_tmp.mkv")?.delete()
            throw e
        }
    }

    /**
     * Checks if the download was successful.
     *
     * @param download the download to check.
     * @param tmpDir the directory where the download is currently stored.
     */
    private fun isDownloadSuccessful(
        download: AnimeDownload,
        tmpDir: UniFile,
    ): Boolean {
        val downloadedVideo = tmpDir.listFiles().orEmpty().filterNot { it.extension == ".tmp" }
        // Size-based filtering is Telegram-specific (see downloadTelegramVideo).
        // For any other source, an ffmpeg exit 0 with a non-empty output is enough:
        // short videos, previews, and small extensions all rely on this.
        return downloadedVideo.size == 1 && downloadedVideo.first().length() > 0L
    }

    /**
     * Checks if the download was successful.
     *
     * @param download the download to check.
     * @param animeDir the anime directory of the download.
     * @param tmpDir the directory where the download is currently stored.
     * @param dirname the real (non temporary) directory name of the download.
     */
    private suspend fun ensureSuccessfulAnimeDownload(
        download: AnimeDownload,
        animeDir: UniFile,
        tmpDir: UniFile,
        dirname: String,
    ) {
        // Ensure that the episode folder has the full video
        val downloadedVideo = tmpDir.listFiles().orEmpty().filterNot { it.extension == ".tmp" }

        // See isDownloadSuccessful: size filtering is Telegram-only.
        val validSize = downloadedVideo.size == 1 && downloadedVideo.first().length() > 0L
        download.status = if (validSize) {
            // Only rename the directory if it's downloaded
            val filename = DiskUtil.buildValidFilename("${download.anime.title} - ${download.episode.name}")
            tmpDir.findFile("${filename}_tmp.mkv")?.delete()
            tmpDir.renameTo(dirname)

            cache.addEpisode(dirname, animeDir, download.anime)

            DiskUtil.createNoMediaFile(tmpDir, context)
            AnimeDownload.State.DOWNLOADED
        } else {
            downloadedVideo.forEach { it.delete() }
            throw Exception("Fichier inférieur à 50 Mo ou média non valide")
        }
    }

    /**
     * Returns true if all the queued downloads are in DOWNLOADED or ERROR state.
     */
    private fun areAllAnimeDownloadsFinished(): Boolean {
        return queueState.value.none { it.status.value <= AnimeDownload.State.DOWNLOADING.value }
    }

    private fun addAllToQueue(downloads: List<AnimeDownload>) {
        _queueState.update {
            downloads.forEach { download ->
                download.status = AnimeDownload.State.QUEUE
            }
            store.addAll(downloads)
            it + downloads
        }
    }

    private fun removeFromQueue(download: AnimeDownload) {
        _queueState.update {
            store.remove(download)
            if (download.status == AnimeDownload.State.DOWNLOADING || download.status == AnimeDownload.State.QUEUE) {
                download.status = AnimeDownload.State.NOT_DOWNLOADED
            }
            it - download
        }
    }

    private inline fun removeFromQueueIf(predicate: (AnimeDownload) -> Boolean) {
        _queueState.update { queue ->
            val downloads = queue.filter { predicate(it) }
            store.removeAll(downloads)
            downloads.forEach { download ->
                if (download.status == AnimeDownload.State.DOWNLOADING ||
                    download.status == AnimeDownload.State.QUEUE
                ) {
                    download.status = AnimeDownload.State.NOT_DOWNLOADED
                }
            }
            queue - downloads.toSet()
        }
    }

    fun removeFromQueue(episodes: List<Episode>) {
        val episodeIds = episodes.map { it.id }
        removeFromQueueIf { it.episode.id in episodeIds }
    }

    fun removeFromQueue(anime: Anime) {
        removeFromQueueIf { it.anime.id == anime.id }
    }

    private fun internalClearQueue() {
        _queueState.update {
            it.forEach { download ->
                if (download.status == AnimeDownload.State.DOWNLOADING ||
                    download.status == AnimeDownload.State.QUEUE
                ) {
                    download.status = AnimeDownload.State.NOT_DOWNLOADED
                }
            }
            store.clear()
            emptyList()
        }
    }

    fun updateQueue(downloads: List<AnimeDownload>) {
        if (queueState == downloads) return

        if (downloads.isEmpty()) {
            clearQueue()
            stop()
            return
        }

        val wasRunning = isRunning

        pause()
        internalClearQueue()
        addAllToQueue(downloads)

        if (wasRunning) {
            start()
        }
    }

    companion object {
        const val TMP_DIR_SUFFIX = "_tmp"
        const val WARNING_NOTIF_TIMEOUT_MS = 30_000L
        const val EPISODES_PER_SOURCE_QUEUE_WARNING_THRESHOLD = 10
        private const val DOWNLOADS_QUEUED_WARNING_THRESHOLD = 20
    }
}

// An episode tries up to this many hosters before it is reported as failed.
private const val MAX_HOSTER_ATTEMPTS = 4
private const val MAX_RESOLUTIONS = 8

// Watchdog of a network download: how often it looks, how long without any data is a stall, and the
// speed (over the last SLOW_WINDOW_MS, after SLOW_AFTER_MS) under which a hoster is left for another.
private const val WATCH_STEP_MS = 5_000L
private const val STALL_MS = 120_000L
private const val SLOW_AFTER_MS = 150_000L
private const val SLOW_WINDOW_MS = 60_000L
private const val SLOW_MIN_BYTES = 6L * 1024 * 1024

private fun hostOf(url: String): String? = url.toHttpUrlOrNull()?.host

// Arbitrary minimum required space to start a download: 200 MB
private const val MIN_DISK_SPACE = 200L * 1024 * 1024

// Parallel downloads keep their pieces in the app cache before the remux.
private const val PARALLEL_DIR = "parallel-dl"
private const val PARALLEL_MIN_FREE_BYTES = 1024L * 1024 * 1024

// Share of the progress bar given to the parallel fetch; the remux takes the rest.
private const val PARALLEL_PHASE_PERCENT = 90

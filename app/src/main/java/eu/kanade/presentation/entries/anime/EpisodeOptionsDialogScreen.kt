package eu.kanade.presentation.entries.anime

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.core.screen.Screen
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeSource
import eu.kanade.tachiyomi.data.multisource.MultiSourceDownloadChoice
import eu.kanade.tachiyomi.data.multisource.MultiSourceDownloadChoiceStore
import eu.kanade.tachiyomi.data.multisource.MultiSourceHosterNames
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import eu.kanade.tachiyomi.data.media.VideoSizeEstimator
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.getChangedAt
import eu.kanade.tachiyomi.ui.player.loader.EpisodeLoader
import eu.kanade.tachiyomi.ui.player.loader.HosterLoader
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.interactor.GetEpisode
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

class EpisodeOptionsDialogScreen(
    private val useExternalDownloader: Boolean,
    private val episodeTitle: String,
    private val episodeId: Long,
    private val animeId: Long,
    private val sourceId: Long,
) : Screen {

    @Composable
    override fun Content() {
        val sm = rememberScreenModel {
            EpisodeOptionsDialogScreenModel(
                episodeId = episodeId,
                animeId = animeId,
                sourceId = sourceId,
            )
        }

        val episode by sm.episode.collectAsState()
        val anime by sm.anime.collectAsState()
        val hosterState by sm.hosterState.collectAsState()
        val hosterExpandedList by sm.hosterExpandedList.collectAsState()
        val selectedHosterVideoIndex by sm.selectedHosterVideoIndex.collectAsState()
        val currentVideo by sm.currentVideo.collectAsState()
        val showAllQualities by sm.showAllQualities.collectAsState()
        val videoSizes by sm.videoSizes.collectAsState()

        EpisodeOptionsDialog(
            useExternalDownloader = useExternalDownloader,
            episodeTitle = episodeTitle,
            episode = episode,
            anime = anime,
            showAllQualities = showAllQualities,
            resultList = hosterState,
            expandedList = hosterExpandedList,
            currentVideo = currentVideo,
            selectedHosterVideoIndex = selectedHosterVideoIndex,
            onShowAllQualities = sm::onShowAllQualities,
            onClickHoster = sm::onClickHoster,
            onClickVideo = sm::onClickVideo,
            getHosterList = sm::getHosterList,
            videoSizes = videoSizes,
        )
    }

    companion object {
        var onDismissDialog: () -> Unit = {}
    }
}

private const val MAX_SIZE_LOOKUPS = 12

/** A player that has not answered after this long is shown as unavailable (tap to retry). */
private const val HOSTER_TIMEOUT_MS = 20_000L

/**
 * Without a preferred video, the best version among the players that already answered is
 * picked this long after the first one answers, instead of waiting for the slowest player.
 */
private const val FIRST_PICK_GRACE_MS = 1_200L

class EpisodeOptionsDialogScreenModel(
    episodeId: Long,
    animeId: Long,
    sourceId: Long,
) : ScreenModel {
    private val sourceManager: AnimeSourceManager = Injekt.get()

    private val _hosterState = MutableStateFlow<Result<List<HosterState>>?>(null)
    val hosterState = _hosterState.asStateFlow()
    private val _hosterExpandedList = MutableStateFlow<List<Boolean>>(emptyList())
    val hosterExpandedList = _hosterExpandedList.asStateFlow()
    private val _selectedHosterVideoIndex = MutableStateFlow(Pair(-1, -1))
    val selectedHosterVideoIndex = _selectedHosterVideoIndex.asStateFlow()
    private val _currentVideo = MutableStateFlow<Video?>(null)
    val currentVideo = _currentVideo.asStateFlow()

    private val _episode = MutableStateFlow<Episode?>(null)
    val episode = _episode.asStateFlow()
    private val _anime = MutableStateFlow<Anime?>(null)
    val anime = _anime.asStateFlow()

    @Suppress("ktlint:standard:backing-property-naming")
    private val _hosterList = MutableStateFlow<List<Hoster>>(emptyList())

    @Suppress("ktlint:standard:backing-property-naming")
    private val _source = MutableStateFlow<AnimeSource?>(null)

    private val _showAllQualities = MutableStateFlow(false)
    val showAllQualities = _showAllQualities.asStateFlow()

    private val _videoSizes = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Estimated size in bytes of the videos listed so far, by video URL. */
    val videoSizes = _videoSizes.asStateFlow()

    private val hasFoundPreferredVideo = AtomicBoolean(false)
    private val firstPickScheduled = AtomicBoolean(false)

    init {

        screenModelScope.launchIO {
            val episode = Injekt.get<GetEpisode>().await(episodeId)!!
            val anime = Injekt.get<GetAnime>().await(animeId)!!
            val source = sourceManager.getOrStub(sourceId)

            _episode.update { _ -> episode }
            _anime.update { _ -> anime }
            _source.update { _ -> source }

            val hosterListResult = withIOContext {
                try {
                    Result.success(EpisodeLoader.getHosters(episode, anime, source))
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            if (hosterListResult.isFailure) {
                _hosterState.update { _ -> Result.failure(hosterListResult.exceptionOrNull()!!) }
                return@launchIO
            }

            val hosterList = hosterListResult.getOrThrow()
            _hosterList.update { _ -> hosterList }
            _hosterExpandedList.update { _ ->
                List(hosterList.size) { true }
            }

            val initialHosterState = hosterList.map { hoster ->
                if (hoster.videoList == null) {
                    HosterState.Loading(hoster.hosterName)
                } else {
                    val videoList = hoster.videoList!!
                    HosterState.Ready(
                        hoster.hosterName,
                        videoList,
                        List(videoList.size) { Video.State.LOAD_VIDEO },
                    )
                }
            }

            _hosterState.update { _ -> Result.success(initialHosterState) }

            try {
                hosterList.mapIndexed { hosterIdx, hoster ->
                    async {
                        val hosterState = loadHoster(source, hoster)

                        _hosterState.updateAt(hosterIdx, hosterState)

                        if (hosterState is HosterState.Ready) {
                            estimateSizes(hosterState.videoList)
                            val prefIndex = hosterState.videoList.indexOfFirst { it.preferred }
                            if (prefIndex != -1) {
                                if (hasFoundPreferredVideo.compareAndSet(false, true)) {
                                    val success =
                                        loadVideo(source, hosterState.videoList[prefIndex], hosterIdx, prefIndex)
                                    if (!success) {
                                        hasFoundPreferredVideo.set(false)
                                    }
                                }
                            } else if (HosterLoader.selectBestVideo(listOf(hosterState)).first != -1) {
                                scheduleFirstPick(source)
                            }
                        }
                    }
                }.awaitAll()

                if (hasFoundPreferredVideo.compareAndSet(false, true)) {
                    if (selectedHosterVideoIndex.value == Pair(-1, -1)) {
                        val hosterStateList = hosterState.value!!.getOrThrow()
                        val (hosterIdx, videoIdx) = HosterLoader.selectBestVideo(hosterStateList)
                        if (hosterIdx == -1) {
                            _hosterState.update { _ ->
                                Result.failure(NoSuchElementException("No available videos"))
                            }
                            return@launchIO
                        }

                        val video = (hosterStateList[hosterIdx] as HosterState.Ready).videoList[videoIdx]

                        loadVideo(source, video, hosterIdx, videoIdx)
                    }
                }
            } catch (e: CancellationException) {
                _hosterState.update { _ ->
                    Result.success(hosterList.map { HosterState.Idle(it.hosterName) })
                }

                throw e
            }
        }
    }

    private suspend fun loadHoster(source: AnimeSource, hoster: Hoster): HosterState =
        withTimeoutOrNull(HOSTER_TIMEOUT_MS) { EpisodeLoader.loadHosterVideos(source, hoster) }
            ?: HosterState.Error(hoster.hosterName)

    private fun scheduleFirstPick(source: AnimeSource) {
        if (!firstPickScheduled.compareAndSet(false, true)) return
        screenModelScope.launchIO {
            delay(FIRST_PICK_GRACE_MS)
            if (!hasFoundPreferredVideo.compareAndSet(false, true)) return@launchIO
            val states = hosterState.value?.getOrNull()
            val (hosterIdx, videoIdx) = states?.let(HosterLoader::selectBestVideo) ?: (-1 to -1)
            val video = (states?.getOrNull(hosterIdx) as? HosterState.Ready)?.videoList?.getOrNull(videoIdx)
            val success = video != null && loadVideo(source, video, hosterIdx, videoIdx)
            if (!success) {
                // Let the next player that answers, or the end of the search, try again.
                hasFoundPreferredVideo.set(false)
                firstPickScheduled.set(false)
            }
        }
    }

    private suspend fun loadVideo(source: AnimeSource, video: Video, hosterIndex: Int, videoIndex: Int): Boolean {
        val selectedHosterState = (_hosterState.value!!.getOrThrow()[hosterIndex] as? HosterState.Ready) ?: return false

        val oldSelectedIndex = _selectedHosterVideoIndex.value
        _selectedHosterVideoIndex.update { _ -> Pair(hosterIndex, videoIndex) }

        _hosterState.updateAt(
            hosterIndex,
            selectedHosterState.getChangedAt(videoIndex, video, Video.State.LOAD_VIDEO),
        )

        val resolvedVideo = if (selectedHosterState.videoState[videoIndex] != Video.State.READY) {
            HosterLoader.getResolvedVideo(source, video)
        } else {
            video
        }

        if (resolvedVideo == null || resolvedVideo.videoUrl.isEmpty()) {
            if (currentVideo.value == null) {
                _hosterState.updateAt(
                    hosterIndex,
                    selectedHosterState.getChangedAt(videoIndex, video, Video.State.ERROR),
                )

                val hosterStateList = hosterState.value?.getOrNull() ?: return false

                val (newHosterIdx, newVideoIdx) = HosterLoader.selectBestVideo(hosterStateList)
                if (newHosterIdx == -1) {
                    // Other players are still searching: the dialog stays open for them.
                    if (hosterStateList.any { it is HosterState.Loading }) return false
                    _hosterState.update { _ ->
                        Result.failure(NoSuchElementException("No available videos"))
                    }
                    return false
                }

                val newVideo = (hosterStateList[newHosterIdx] as HosterState.Ready).videoList[newVideoIdx]

                return loadVideo(source, newVideo, newHosterIdx, newVideoIdx)
            } else {
                _selectedHosterVideoIndex.update { _ -> oldSelectedIndex }
                _hosterState.updateAt(
                    hosterIndex,
                    selectedHosterState.getChangedAt(videoIndex, video, Video.State.ERROR),
                )
                return false
            }
        }

        _hosterState.updateAt(
            hosterIndex,
            selectedHosterState.getChangedAt(videoIndex, resolvedVideo, Video.State.READY),
        )
        _currentVideo.update { _ -> resolvedVideo }

        return true
    }

    /** Sizes are looked up in the background; each one shows up as soon as it is known. */
    private fun estimateSizes(videos: List<Video>) {
        videos.take(MAX_SIZE_LOOKUPS).forEach { video ->
            screenModelScope.launchIO {
                val size = VideoSizeEstimator.estimate(video) ?: return@launchIO
                _videoSizes.update { it + (video.videoUrl to size) }
            }
        }
    }

    private fun <T> MutableStateFlow<Result<List<T>>?>.updateAt(index: Int, newValue: T) {
        this.update { values ->
            values?.getOrNull()?.let {
                Result.success(
                    it.toMutableList().apply {
                        this[index] = newValue
                    },
                )
            } ?: values
        }
    }

    fun onShowAllQualities(value: Boolean) {
        _showAllQualities.update { _ -> value }
    }

    fun onClickHoster(hosterIndex: Int) {
        val hosterState = hosterState.value?.getOrNull()?.getOrNull(hosterIndex) ?: return

        when (hosterState) {
            is HosterState.Ready -> {
                _hosterExpandedList.update { values ->
                    values.toMutableList().apply {
                        this[hosterIndex] = !hosterExpandedList.value[hosterIndex]
                    }
                }
            }
            is HosterState.Error, is HosterState.Idle -> {
                val hosterName = hosterState.name
                _hosterState.updateAt(hosterIndex, HosterState.Loading(hosterName))

                screenModelScope.launchIO {
                    val newHosterState = loadHoster(_source.value!!, _hosterList.value[hosterIndex])
                    _hosterState.updateAt(hosterIndex, newHosterState)
                    (newHosterState as? HosterState.Ready)?.let { estimateSizes(it.videoList) }
                }
            }
            is HosterState.Loading -> {}
        }
    }

    fun onClickVideo(hosterIndex: Int, videoIndex: Int) {
        val video = (_hosterState.value?.getOrNull()?.getOrNull(hosterIndex) as? HosterState.Ready)
            ?.videoList
            ?.getOrNull(videoIndex)
            ?: return

        screenModelScope.launchIO {
            val success = loadVideo(_source.value!!, video, hosterIndex, videoIndex)
            if (success) {
                _showAllQualities.update { _ -> false }
            }
        }
    }

    fun getHosterList(): List<Hoster>? {
        val hosterStateList = hosterState.value?.getOrNull() ?: return null
        return _hosterList.value.mapIndexed { index, h ->
            if (hosterStateList[index] is HosterState.Ready) {
                Hoster(
                    hosterName = h.hosterName,
                    hosterUrl = h.hosterUrl,
                    videoList = (hosterStateList[index] as HosterState.Ready).videoList,
                    internalData = h.internalData,
                    memo = h.memo,
                )
            } else {
                h
            }
        }
    }
}

@Composable
fun EpisodeOptionsDialog(
    useExternalDownloader: Boolean,
    episodeTitle: String,
    episode: Episode?,
    anime: Anime?,
    showAllQualities: Boolean,
    resultList: Result<List<HosterState>>? = null,
    expandedList: List<Boolean>,
    currentVideo: Video?,
    selectedHosterVideoIndex: Pair<Int, Int>,
    onShowAllQualities: (Boolean) -> Unit,
    onClickHoster: (Int) -> Unit,
    onClickVideo: (Int, Int) -> Unit,
    getHosterList: () -> List<Hoster>?,
    videoSizes: Map<String, Long> = emptyMap(),
) {
    val context = LocalContext.current
    val hosters = resultList?.getOrNull()
    val failed = resultList?.isFailure == true || (hosters != null && hosters.isEmpty())

    LaunchedEffect(failed) {
        if (failed) {
            logcat(LogPriority.ERROR) { "Error getting links" }
            context.toast("Aucune vidéo disponible pour cet épisode")
            EpisodeOptionsDialogScreen.onDismissDialog()
        }
    }

    val ready = currentVideo != null && currentVideo.videoUrl.isNotEmpty()
    val picking = showAllQualities || !ready

    Column(
        modifier = Modifier
            .animateContentSize()
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 20.dp, bottom = 12.dp)
            .windowInsetsPadding(WindowInsets.systemBars),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EpisodeOptionsHeader(
            episodeTitle = episodeTitle,
            animeTitle = anime?.title,
            onBack = if (showAllQualities && ready) {
                { onShowAllQualities(false) }
            } else {
                null
            },
        )

        when {
            hosters == null || episode == null || anime == null -> SearchingLine(emptyList())
            failed -> {}
            picking -> Column {
                if (!ready) SearchingLine(hosters)
                VersionPicker(
                    hosters = hosters,
                    expanded = expandedList,
                    selected = selectedHosterVideoIndex,
                    videoSizes = videoSizes,
                    onClickHoster = onClickHoster,
                    onClickVideo = onClickVideo,
                )
            }
            else -> EpisodeActions(
                useExternalDownloader = useExternalDownloader,
                episode = episode,
                anime = anime,
                hosters = hosters,
                currentVideo = currentVideo!!,
                selectedHosterVideoIndex = selectedHosterVideoIndex,
                videoSizes = videoSizes,
                onShowAllQualities = { onShowAllQualities(true) },
                getHosterList = getHosterList,
            )
        }
    }
}

@Composable
private fun EpisodeActions(
    useExternalDownloader: Boolean,
    episode: Episode,
    anime: Anime,
    hosters: List<HosterState>,
    currentVideo: Video,
    selectedHosterVideoIndex: Pair<Int, Int>,
    videoSizes: Map<String, Long>,
    onShowAllQualities: () -> Unit,
    getHosterList: () -> List<Hoster>?,
) {
    val downloadManager = Injekt.get<AnimeDownloadManager>()
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copiedString = stringResource(AYMR.strings.copied_video_link_to_clipboard)
    val hosterName = hosters.getOrNull(selectedHosterVideoIndex.first)?.name
    val close = { EpisodeOptionsDialogScreen.onDismissDialog() }

    val downloadEpisode: (Boolean) -> Unit = { external ->
        // Multi-source works: the picked source and quality become the series' choice,
        // reused by the "next 1, 5, 10, 20, 25 episodes" downloads.
        if (anime.source == MultiSourceAnimeSource.ID) {
            val (sourceName, baseName) = hosterName?.let(MultiSourceHosterNames::split) ?: (null to "")
            if (sourceName != null) {
                Injekt.get<MultiSourceDownloadChoiceStore>().save(
                    anime.url,
                    MultiSourceDownloadChoice(
                        sourceName = sourceName,
                        hosterName = baseName,
                        resolution = currentVideo.resolution,
                        videoTitle = currentVideo.videoTitle,
                    ),
                )
                context.toast("Ce choix sera utilisé pour les téléchargements groupés de cette série")
            }
        }
        downloadManager.downloadEpisodes(anime, listOf(episode), true, external, currentVideo)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SelectedVersionCard(
            label = versionLabel(hosterName, currentVideo, videoSizes[currentVideo.videoUrl]),
            onClick = onShowAllQualities,
        )

        PrimaryActions(
            onWatch = {
                scope.launch {
                    MainActivity.startPlayerActivity(
                        context,
                        anime.id,
                        episode.id,
                        false,
                        anime.source,
                        currentVideo,
                        selectedHosterVideoIndex.first,
                        selectedHosterVideoIndex.second,
                        getHosterList(),
                    )
                }
                close()
            },
            onDownload = {
                downloadEpisode(useExternalDownloader)
                close()
            },
        )

        Column {
            SheetDivider()
            SecondaryAction(
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                text = "Lire avec une autre appli",
                onClick = {
                    scope.launch {
                        MainActivity.startPlayerActivity(context, anime.id, episode.id, true, anime.source, currentVideo)
                    }
                    close()
                },
            )
            SecondaryAction(
                icon = Icons.Outlined.SystemUpdateAlt,
                text = if (useExternalDownloader) "Télécharger dans Shiro" else "Télécharger avec une autre appli",
                onClick = {
                    downloadEpisode(!useExternalDownloader)
                    close()
                },
            )
            SecondaryAction(
                icon = Icons.Outlined.ContentCopy,
                text = "Copier le lien de la vidéo",
                onClick = {
                    clipboardManager.setText(AnnotatedString(currentVideo.videoUrl))
                    scope.launch {
                        if (currentVideo.usesHttpServer()) {
                            MainActivity.startHttpServerService(context, anime.source)
                        }
                        context.toast(copiedString)
                    }
                },
            )
        }
    }
}

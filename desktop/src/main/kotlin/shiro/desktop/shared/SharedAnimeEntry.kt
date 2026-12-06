package shiro.desktop.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.entries.anime.AnimeScreen
import eu.kanade.presentation.entries.anime.DuplicateAnimeDialog
import eu.kanade.presentation.entries.anime.EpisodeSettingsDialog
import eu.kanade.presentation.entries.anime.SeasonSettingsDialog
import eu.kanade.presentation.entries.components.SetIntervalDialog
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeMapper
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeSource
import eu.kanade.tachiyomi.data.multisource.MultiSourceMappingSummary
import eu.kanade.tachiyomi.data.multisource.summary
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreenModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shiro.desktop.anime.Playback
import shiro.desktop.anime.toText
import shiro.extensions.EpisodeVideos
import shiro.extensions.HosterVideos
import shiro.library.AnimeLibrary
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.presentation.core.components.material.Scaffold

/**
 * The mobile work page on the PC: same screen and same model as the phone. Playing an episode
 * asks which player to use (the phone's player screen does that), then plays in the PC player
 * from where it stopped. Downloads, trackers and the dialogs of the phone come later.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedAnimeEntry(
    animeId: Long,
    library: AnimeLibrary,
    playback: Playback,
    onBack: () -> Unit,
    onOpenAnime: (Long) -> Unit,
) {
    val screenModel = remember(animeId) { AnimeScreenModel(animeId, isFromSource = false) }
    DisposableEffect(screenModel) { onDispose { screenModel.dispose() } }
    val state by screenModel.state.collectAsState()
    var playing by remember(animeId) { mutableStateOf<Episode?>(null) }
    val scope = rememberCoroutineScope()
    var mapping by remember(animeId) { mutableStateOf<MultiSourceMappingSummary?>(null) }
    // Completes with the reason nothing can play, or null once the episodes can be played.
    val mappingDone = remember(animeId) { CompletableDeferred<String?>() }

    TachiyomiTheme {
        val success = state as? AnimeScreenModel.State.Success
        if (success == null) {
            Scaffold { padding ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            return@TachiyomiTheme
        }

        // A multi-source work plays through the episodes mapped to the installed sources:
        // the mapping runs when the work opens, as the phone does in its sources sheet.
        LaunchedEffect(animeId) {
            if (success.source.id != MultiSourceAnimeSource.ID) {
                mappingDone.complete(null)
                return@LaunchedEffect
            }
            if (Injekt.get<AnimeSourceManager>().getAll().isEmpty()) {
                mappingDone.complete(NO_EXTENSION)
                return@LaunchedEffect
            }
            val mapper = MultiSourceAnimeMapper()
            val url = success.anime.url
            // An empty mapping is not kept: an extension may have been added since.
            val cached = mapper.cached(url)?.takeIf { it.assignedEpisodes > 0 }
            if (cached != null) {
                mapping = cached.summary()
                mappingDone.complete(null)
                return@LaunchedEffect
            }
            mapping = MultiSourceMappingSummary(loading = true, totalEpisodes = 0, assignedEpisodes = 0, complete = false)
            val result = withContext(Dispatchers.IO) { runCatching { mapper.map(url, emptySet()) } }
            val report = result.getOrNull()?.report
            mapping = report?.summary()
                ?: MultiSourceMappingSummary(loading = false, totalEpisodes = 0, assignedEpisodes = 0, complete = false)
            mappingDone.complete(
                result.exceptionOrNull()?.toText()
                    ?: result.getOrNull()?.error,
            )
        }

        fun play(episode: Episode, video: Video) {
            playing = null
            library.recordHistory(episode.id)
            val resume = episode.lastSecondSeen.takeIf {
                !episode.seen && episode.totalSeconds > 0 && it < episode.totalSeconds * 0.95
            } ?: 0L
            playback.play(video, success.anime.title, episode.name, startAtMs = resume) { position, duration ->
                playback.io.launch { library.saveProgress(episode.id, position, duration) }
            }
        }

        AnimeScreen(
            state = success,
            snackbarHostState = screenModel.snackbarHostState,
            nextUpdate = success.anime.expectedNextUpdate,
            sourceMapping = mapping,
            isTabletUi = true,
            episodeSwipeStartAction = screenModel.episodeSwipeStartAction,
            episodeSwipeEndAction = screenModel.episodeSwipeEndAction,
            showNextEpisodeAirTime = screenModel.showNextEpisodeAirTime,
            alwaysUseExternalPlayer = false,
            navigateUp = onBack,
            onEpisodeClicked = { episode, _ -> playing = episode },
            onDownloadEpisode = null,
            onAddToLibraryClicked = screenModel::toggleFavorite,
            onWebViewClicked = null,
            onWebViewLongClicked = null,
            onMusicClicked = null,
            onTagSearch = {},
            onFilterButtonClicked = screenModel::showSettingsDialog,
            onRefresh = { screenModel.fetchAllFromSource() },
            onContinueWatching = { screenModel.getNextUnseenEpisode()?.let { playing = it } },
            onSearch = { _, _ -> },
            onCoverClicked = {},
            onShareClicked = null,
            onDownloadActionClicked = null,
            onEditCategoryClicked = screenModel::showChangeCategoryDialog.takeIf { success.anime.favorite },
            onEditFetchIntervalClicked = screenModel::showSetAnimeFetchIntervalDialog.takeIf {
                screenModel.isUpdateIntervalEnabled && success.anime.favorite
            },
            onMigrateClicked = null,
            changeAnimeSkipIntro = null,
            onMultiBookmarkClicked = screenModel::bookmarkEpisodes,
            onMultiFillermarkClicked = screenModel::fillermarkEpisodes,
            onMultiMarkAsSeenClicked = screenModel::markEpisodesSeen,
            onMarkPreviousAsSeenClicked = screenModel::markPreviousEpisodeSeen,
            onMultiDeleteClicked = {},
            onEpisodeSwipe = screenModel::episodeSwipe,
            onEpisodeSelected = screenModel::toggleSelection,
            onAllEpisodeSelected = screenModel::toggleAllSelection,
            onInvertSelection = screenModel::invertSelection,
            onSeasonClicked = { onOpenAnime(it.anime.id) },
            onContinueWatchingClicked = null,
            onRelatedAnimeClicked = { onOpenAnime(it.id) },
            onRelatedAnimeLongClicked = {},
            relatedAnimeDisplayMode = screenModel.relatedAnimeDisplayMode,
        )

        EntryDialogs(success, screenModel, onOpenAnime)

        playing?.let { episode ->
            PlayerChoice(
                source = success.source,
                episode = episode,
                ready = mappingDone,
                onDismiss = { playing = null },
                onPlay = { video -> scope.launch(Dispatchers.Main) { play(episode, video) } },
            )
        }
    }
}

/** Players offered by the source for an episode, grouped by host. */
@Composable
private fun PlayerChoice(
    source: AnimeSource,
    episode: Episode,
    ready: Deferred<String?>,
    onDismiss: () -> Unit,
    onPlay: (Video) -> Unit,
) {
    var groups by remember(episode.id) { mutableStateOf<Result<List<HosterVideos>>?>(null) }
    var attempt by remember(episode.id) { mutableStateOf(0) }
    var blocked by remember(episode.id) { mutableStateOf(false) }
    LaunchedEffect(episode.id, attempt) {
        groups = null
        val reason = ready.await()
        blocked = reason != null
        groups = if (reason != null) {
            Result.failure(IllegalStateException(reason))
        } else {
            runCatching { EpisodeVideos.load(source, episode.toSEpisode()) }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(episode.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                val result = groups
                when {
                    result == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Recherche des lecteurs…", Modifier.padding(start = 12.dp))
                    }
                    result.isFailure -> Text(result.exceptionOrNull()!!.playerError(source))
                    else -> {
                        val usable = result.getOrThrow().filter { it.videos.isNotEmpty() }
                        if (usable.isEmpty()) Text("Aucun lecteur ne répond pour cet épisode.")
                        usable.forEach { group ->
                            if (group.name != Hoster.NO_HOSTER_LIST) {
                                Text(
                                    group.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                                )
                            }
                            group.videos.forEach { video ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { onPlay(video) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text(video.videoTitle.ifBlank { video.videoUrl }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (groups?.isFailure == true && !blocked) TextButton(onClick = { attempt++ }) { Text("Réessayer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

private fun Episode.toSEpisode(): SEpisode = SEpisode.create().also {
    it.url = url
    it.name = name
    it.date_upload = dateUpload
    it.episode_number = episodeNumber.toFloat()
    it.scanlator = scanlator
}

// The multi-source messages are written for the user (no source mapped, sources tried).
private fun Throwable.playerError(source: AnimeSource): String =
    if (source.id == MultiSourceAnimeSource.ID && this is IllegalStateException && !message.isNullOrBlank()) {
        message!!
    } else {
        toText()
    }

private const val NO_EXTENSION =
    "Aucune extension installée. Ajoute-en dans Explorer, Sources et extensions, pour lire les épisodes."

/** The dialogs of the work page that make sense on the PC (no downloads, trackers or migration yet). */
@Composable
private fun EntryDialogs(state: AnimeScreenModel.State.Success, screenModel: AnimeScreenModel, onOpenAnime: (Long) -> Unit) {
    val dismiss = screenModel::dismissDialog
    when (val dialog = state.dialog) {
        is AnimeScreenModel.Dialog.ChangeCategory -> ChangeCategoryDialog(
            initialSelection = dialog.initialSelection,
            onDismissRequest = dismiss,
            onEditCategories = null,
            onConfirm = { include, _ -> screenModel.moveAnimeToCategoriesAndAddToLibrary(dialog.anime, include) },
        )
        is AnimeScreenModel.Dialog.DuplicateAnime -> DuplicateAnimeDialog(
            onDismissRequest = dismiss,
            onConfirm = { screenModel.toggleFavorite(onRemoved = {}, checkDuplicate = false) },
            onOpenAnime = { onOpenAnime(dialog.duplicate.id) },
            onMigrate = { onOpenAnime(dialog.duplicate.id) },
        )
        AnimeScreenModel.Dialog.EpisodeSettingsSheet -> EpisodeSettingsDialog(
            onDismissRequest = dismiss,
            anime = state.anime,
            onDownloadFilterChanged = screenModel::setDownloadedFilter,
            onUnseenFilterChanged = screenModel::setUnseenFilter,
            onBookmarkedFilterChanged = screenModel::setBookmarkedFilter,
            onFillermarkedFilterChanged = screenModel::setFillermarkedFilter,
            onSortModeChanged = screenModel::setSorting,
            onDisplayModeChanged = screenModel::setDisplayMode,
            onShowPreviewsEnabled = screenModel::showEpisodePreviews,
            onShowSummariesEnabled = screenModel::showEpisodeSummaries,
            onSetAsDefault = screenModel::setCurrentSettingsAsDefault,
        )
        AnimeScreenModel.Dialog.SeasonSettingsSheet -> SeasonSettingsDialog(
            onDismissRequest = dismiss,
            anime = state.anime,
            onDownloadFilterChanged = screenModel::setSeasonDownloadedFilter,
            onUnseenFilterChanged = screenModel::setSeasonUnseenFilter,
            onStartedFilterChanged = screenModel::setSeasonStartedFilter,
            onCompletedFilterChanged = screenModel::setSeasonCompletedFilter,
            onBookmarkedFilterChanged = screenModel::setSeasonBookmarkedFilter,
            onFillermarkedFilterChanged = screenModel::setSeasonFillermarkedFilter,
            onSortModeChanged = screenModel::setSeasonSorting,
            onDisplayGridModeChanged = screenModel::setSeasonDisplayGridMode,
            onDisplayGridSizeChanged = screenModel::setSeasonDisplayGridSize,
            onOverlayDownloadedChanged = screenModel::setSeasonDownloadOverlay,
            onOverlayUnseenChanged = screenModel::setSeasonUnseenOverlay,
            onOverlayLocalChanged = screenModel::setSeasonLocalOverlay,
            onOverlayLangChanged = screenModel::setSeasonLangOverlay,
            onOverlayContinueChanged = screenModel::setSeasonContinueOverlay,
            onDisplayModeChanged = screenModel::setSeasonDisplayMode,
            onSetAsDefault = screenModel::setSeasonCurrentSettingsAsDefault,
        )
        is AnimeScreenModel.Dialog.SetAnimeFetchInterval -> SetIntervalDialog(
            interval = dialog.anime.fetchInterval,
            nextUpdate = dialog.anime.expectedNextUpdate,
            onDismissRequest = dismiss,
            isManga = false,
            onValueChanged = { interval: Int -> screenModel.setFetchInterval(dialog.anime, interval) }
                .takeIf { screenModel.isUpdateIntervalEnabled },
        )
        // Downloads, trackers, migration, cover viewer, skip intro and qualities come later.
        else -> if (dialog != null) LaunchedEffect(dialog) { dismiss() }
    }
}

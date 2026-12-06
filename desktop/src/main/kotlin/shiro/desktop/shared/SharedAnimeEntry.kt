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
import eu.kanade.presentation.entries.anime.AnimeScreen
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreenModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import shiro.desktop.anime.Playback
import shiro.desktop.anime.toText
import shiro.extensions.EpisodeVideos
import shiro.extensions.HosterVideos
import shiro.library.AnimeLibrary
import tachiyomi.domain.items.episode.model.Episode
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
            onEditCategoryClicked = null,
            onEditFetchIntervalClicked = null,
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

        playing?.let { episode ->
            PlayerChoice(
                source = success.source,
                episode = episode,
                onDismiss = { playing = null },
                onPlay = { video -> scope.launch(Dispatchers.Main) { play(episode, video) } },
            )
        }
    }
}

/** Players offered by the source for an episode, grouped by host. */
@Composable
private fun PlayerChoice(source: AnimeSource, episode: Episode, onDismiss: () -> Unit, onPlay: (Video) -> Unit) {
    var groups by remember(episode.id) { mutableStateOf<Result<List<HosterVideos>>?>(null) }
    var attempt by remember(episode.id) { mutableStateOf(0) }
    LaunchedEffect(episode.id, attempt) {
        groups = null
        groups = runCatching { EpisodeVideos.load(source, episode.toSEpisode()) }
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
                    result.isFailure -> Text(result.exceptionOrNull()!!.toText())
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
            if (groups?.isFailure == true) TextButton(onClick = { attempt++ }) { Text("Réessayer") }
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

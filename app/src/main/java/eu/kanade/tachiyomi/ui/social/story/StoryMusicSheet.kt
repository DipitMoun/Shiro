package eu.kanade.tachiyomi.ui.social.story

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.library.components.EntryComfortableGridItem
import eu.kanade.tachiyomi.data.social.story.ThemeResolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.entries.anime.model.AnimeCover
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.library.components.AnimeUpcomingLoader
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import eu.kanade.tachiyomi.data.media.MediaEngine
import eu.kanade.tachiyomi.data.social.story.AnimeThemesClient
import eu.kanade.tachiyomi.data.social.story.ThemeAnime
import eu.kanade.tachiyomi.data.social.story.ThemeOption
import eu.kanade.tachiyomi.data.social.story.ThemeRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.domain.entries.anime.interactor.GetAnimeFavorites
import tachiyomi.domain.entries.anime.model.Anime
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** The work whose themes are shown: one of the library, or any of the AnimeThemes catalogue. */
private data class WorkChoice(
    val title: String,
    val anilistId: Long?,
    val anime: Anime?,
    val coverUrl: String?,
)

private sealed interface ThemesState {
    data object Loading : ThemesState
    data class Ready(val anilistId: Long, val themes: List<ThemeOption>) : ThemesState
    data class Message(val text: String) : ThemesState
}

/**
 * Picks an opening or an ending of an anime of the library, and where to start it. Only the
 * reference of the theme is kept; nothing of AnimeThemes is downloaded.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryMusicSheet(onDismiss: () -> Unit, onPicked: (ThemeRef) -> Unit) {
    var work by remember { mutableStateOf<WorkChoice?>(null) }
    var theme by remember { mutableStateOf<ThemeOption?>(null) }
    var anilistId by remember { mutableStateOf<Long?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 320.dp, max = 560.dp)) {
            val selectedWork = work
            val selectedTheme = theme
            when {
                selectedWork == null -> LibraryStep(onPick = { work = it })
                selectedTheme == null -> ThemesStep(
                    work = selectedWork,
                    onBack = { work = null },
                    onPick = { id, option -> anilistId = id; theme = option },
                )
                else -> StartStep(
                    title = selectedWork.title,
                    theme = selectedTheme,
                    onBack = { theme = null },
                    anilistId = anilistId ?: 0L,
                    onConfirm = { start, length ->
                        onPicked(
                            ThemeRef(
                                anilistId = anilistId ?: return@StartStep,
                                themeId = selectedTheme.themeId,
                                startSeconds = start,
                                lengthSeconds = length,
                                label = "${selectedWork.title} · ${selectedTheme.slug}",
                                slug = selectedTheme.slug.takeIf { it.isNotBlank() },
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun LibraryStep(onPick: (WorkChoice) -> Unit) {
    var query by remember { mutableStateOf("") }
    val library by produceState<List<Anime>>(emptyList()) {
        value = withContext(Dispatchers.IO) { runCatching { Injekt.get<GetAnimeFavorites>().await() }.getOrDefault(emptyList()) }
    }
    val searching = query.trim().length >= MIN_SEARCH
    // The whole AnimeThemes catalogue, after a short pause in the typing.
    var attempt by remember { mutableIntStateOf(0) }
    val found by produceState<CatalogState>(CatalogState.Idle, query.trim(), attempt) {
        val text = query.trim()
        if (text.length < MIN_SEARCH) {
            value = CatalogState.Idle
            return@produceState
        }
        value = CatalogState.Loading
        delay(SEARCH_DEBOUNCE_MS)
        val result = AnimeThemesClient(uy.kohesive.injekt.Injekt.get<eu.kanade.tachiyomi.network.NetworkHelper>().client).searchAnime(text)
        value = if (result == null) CatalogState.Failed else CatalogState.Ready(result)
    }
    val shown = remember(library) { library.sortedBy { it.title } }
    Text("Musique de la story", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    Text(
        "Cherche dans tout le catalogue AnimeThemes, ou pars de ta bibliothèque",
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("Rechercher un anime…") },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
    )
    if (searching) {
        when (val state = found) {
            CatalogState.Idle, CatalogState.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
            CatalogState.Failed -> {
                Text(
                    "AnimeThemes ne répond pas pour le moment.",
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { attempt++ }) { Text("Réessayer") }
            }
            is CatalogState.Ready -> if (state.items.isEmpty()) {
                Text(
                    "Aucun anime avec des thèmes pour « ${query.trim()} ».",
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(state.items, key = { it.anilistId }) { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onPick(WorkChoice(item.title, item.anilistId, null, item.coverUrl)) },
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                CatalogCover(item.coverUrl, Modifier.width(52.dp))
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = listOfNotNull(item.year?.toString(), "${item.themeCount} thèmes").joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            gridItems(shown, key = { it.id }) { item ->
                EntryComfortableGridItem(
                    title = item.title,
                    titleMaxLines = 2,
                    coverData = item.asCover(),
                    onClick = { onPick(WorkChoice(item.title, null, item, null)) },
                    onLongClick = { onPick(WorkChoice(item.title, null, item, null)) },
                )
            }
        }
    }
}

private const val MIN_SEARCH = 2
private const val SEARCH_DEBOUNCE_MS = 350L

private sealed interface CatalogState {
    data object Idle : CatalogState
    data object Loading : CatalogState
    data object Failed : CatalogState
    data class Ready(val items: List<ThemeAnime>) : CatalogState
}

/** The cover of a catalogue result: a picture from AnimeThemes, or a neutral tile. */
@Composable
private fun CatalogCover(url: String?, modifier: Modifier) {
    Box(
        modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            coil3.compose.AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun Anime.asCover() = AnimeCover(
    animeId = id,
    sourceId = source,
    isAnimeFavorite = favorite,
    url = thumbnailUrl,
    lastModified = coverLastModified,
)

@Composable
private fun ThemesStep(work: WorkChoice, onBack: () -> Unit, onPick: (Long, ThemeOption) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val state by produceState<ThemesState>(ThemesState.Loading, work, attempt) {
        value = ThemesState.Loading
        value = withContext(Dispatchers.IO) {
            val id = work.anilistId
                ?: work.anime?.let { runCatching { AnimeUpcomingLoader().aniListIdFor(it) }.getOrNull()?.toLong() }
                ?: return@withContext ThemesState.Message("Cette œuvre n'est pas reliée à AniList, ses thèmes sont introuvables.")
            val themes = AnimeThemesClient(uy.kohesive.injekt.Injekt.get<eu.kanade.tachiyomi.network.NetworkHelper>().client).themesFor(id.toLong())
            when {
                themes == null -> ThemesState.Message("AnimeThemes ne répond pas pour le moment. Réessaie plus tard.")
                themes.isEmpty() -> ThemesState.Message("Aucun thème trouvé pour cette œuvre.")
                else -> ThemesState.Ready(id.toLong(), themes)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
        Text(work.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    when (val s = state) {
        ThemesState.Loading -> CircularProgressIndicator(Modifier.padding(24.dp))
        is ThemesState.Message -> {
            Text(s.text, modifier = Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { attempt++ }) { Text("Réessayer") }
        }
        is ThemesState.Ready -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(s.themes, key = { it.themeId }) { option ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(s.anilistId, option) },
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (work.anime != null) {
                            ItemCover.Book(
                                modifier = Modifier.width(52.dp),
                                data = work.anime.asCover(),
                                shape = RoundedCornerShape(8.dp),
                            )
                        } else {
                            CatalogCover(work.coverUrl, Modifier.width(52.dp))
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                text = option.slug.ifBlank { "Thème" },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = option.songTitle ?: work.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            option.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                                Text(
                                    text = artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun StartStep(title: String, theme: ThemeOption, anilistId: Long, onBack: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    var start by remember { mutableFloatStateOf(0f) }
    // Length of the extract in seconds; 0 is the whole theme.
    var length by remember { mutableIntStateOf(15) }
    val seconds = start.toInt()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resolver = remember { ThemeResolver(uy.kohesive.injekt.Injekt.get<eu.kanade.tachiyomi.network.NetworkHelper>().client) }
    val player = remember { MediaEngine.newPlayer(context, video = false) }
    var playing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var stopJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var waiting by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_READY || !waiting) return
                waiting = false
                loading = false
                playing = true
                // The preview stops where the extract stops; a whole theme is heard for as long as it lasts.
                val previewMs = if (length == 0) (player.duration - start.toInt() * 1000L).coerceAtLeast(2_000L) else length * 1000L
                stopJob?.cancel()
                stopJob = scope.launch {
                    delay(previewMs)
                    stopJob = null
                    player.pause()
                    playing = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                waiting = false
                loading = false
                playing = false
                problem = "Lecture impossible"
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    fun stop() {
        stopJob?.cancel()
        player.pause()
        playing = false
    }
    fun listen() {
        if (playing) return stop()
        loading = true
        problem = null
        scope.launch {
            val ref = ThemeRef(anilistId, theme.themeId, seconds, null, theme.slug.takeIf { it.isNotBlank() })
            val url = runCatching { resolver.resolve(ref).streamUrl }.getOrNull()
            if (url == null) {
                loading = false
                problem = "Extrait introuvable pour le moment"
                return@launch
            }
            waiting = true
            player.setMediaItem(MediaItem.fromUri(url), seconds * 1000L)
            player.prepare()
            player.playWhenReady = true
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
        Text("${title} · ${theme.slug}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Text("Début de l'extrait : $seconds s", modifier = Modifier.padding(top = 18.dp))
    Slider(value = start, onValueChange = { start = it; if (playing) stop() }, valueRange = 0f..120f, steps = 119)
    Text("Durée de l'extrait", modifier = Modifier.padding(top = 4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)) {
        listOf(15 to "15 s", 30 to "30 s", 60 to "1 min", 0 to "Complet").forEach { (value, label) ->
            androidx.compose.material3.FilterChip(
                selected = length == value,
                onClick = { length = value; if (playing) stop() },
                label = { Text(label) },
            )
        }
    }
    FilledTonalButton(onClick = ::listen, enabled = !loading) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(if (playing) "Arrêter" else "Écouter depuis $seconds s")
    }
    problem?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
    Text(
        "La story dure autant que l'extrait. Tes amis l'écoutent en direct depuis AnimeThemes, rien n'est copié.",
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(onClick = { onConfirm(seconds, length) }, modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) { Text("Choisir") }
}

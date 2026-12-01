package eu.kanade.tachiyomi.ui.entries.anime.music

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.data.music.MusicPlayer
import eu.kanade.tachiyomi.data.music.MusicTrack
import eu.kanade.tachiyomi.data.social.story.AnimeThemesClient
import eu.kanade.tachiyomi.data.social.story.ThemeAnime
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Songs of one anime (openings, endings, inserts) from AnimeThemes. The anime is found by its
 * title in the catalogue; when the match is not sure, the user picks it.
 */
class AnimeMusicScreenModel(private val animeTitle: String) : StateScreenModel<AnimeMusicScreenModel.State>(State()) {

    data class State(
        val loading: Boolean = true,
        val picking: Boolean = false,
        val query: String = "",
        val candidates: List<ThemeAnime> = emptyList(),
        val selected: ThemeAnime? = null,
        val tracks: List<MusicTrack> = emptyList(),
        val failed: Boolean = false,
    )

    private val client = AnimeThemesClient(Injekt.get())
    private var started = false
    private var job: Job? = null

    /** Loads once, when the sheet is first opened. */
    fun start() {
        if (started) return
        started = true
        search(animeTitle, auto = true)
    }

    fun setQuery(text: String) = mutableState.update { it.copy(query = text) }

    fun startPicking() = mutableState.update { it.copy(picking = true, query = it.query.ifBlank { animeTitle }) }

    fun cancelPicking() = mutableState.update { it.copy(picking = false) }

    fun submitQuery() = search(mutableState.value.query.trim(), auto = false)

    fun select(anime: ThemeAnime) = load(anime)

    private fun search(text: String, auto: Boolean) {
        if (text.isBlank()) return
        job?.cancel()
        mutableState.update { it.copy(loading = true, failed = false) }
        job = screenModelScope.launch {
            val found = client.searchAnime(text)
            if (found == null) {
                mutableState.update { it.copy(loading = false, failed = true) }
                return@launch
            }
            val best = found.maxByOrNull { similarity(animeTitle, it.title) }
            val sure = auto && best != null && similarity(animeTitle, best.title) >= SURE
            if (sure) {
                mutableState.update { it.copy(candidates = found) }
                load(best!!)
            } else {
                mutableState.update { it.copy(loading = false, candidates = found, picking = true, query = text) }
            }
        }
    }

    private fun load(anime: ThemeAnime) {
        job?.cancel()
        mutableState.update { it.copy(loading = true, failed = false, picking = false, selected = anime) }
        job = screenModelScope.launch {
            val bundle = client.bundleFor(anime.anilistId)
            if (bundle == null) {
                mutableState.update { it.copy(loading = false, failed = true) }
                return@launch
            }
            val name = bundle.title ?: anime.title
            val tracks = bundle.themes.map { theme ->
                MusicTrack(
                    id = theme.id,
                    type = theme.type,
                    slug = theme.slug,
                    title = theme.songTitle ?: theme.slug,
                    artist = theme.artist,
                    animeTitle = name,
                    coverUrl = bundle.coverUrl ?: anime.coverUrl,
                    audioUrl = theme.audioLink,
                    videoUrl = theme.videoLink,
                )
            }.sortedWith(compareBy({ order(it.type) }, { it.slug.filter(Char::isDigit).toIntOrNull() ?: 0 }))
            mutableState.update { it.copy(loading = false, tracks = tracks) }
        }
    }

    private fun order(type: String) = when (type) {
        "OP" -> 0
        "ED" -> 1
        else -> 2
    }

    private companion object {
        const val SURE = 0.75

        fun tokens(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(' ').filter { it.isNotEmpty() }

        fun similarity(a: String, b: String): Double {
            val ta = tokens(a)
            val tb = tokens(b)
            if (ta.isEmpty() || tb.isEmpty()) return 0.0
            val sa = ta.joinToString(" ")
            val sb = tb.joinToString(" ")
            if (sa == sb) return 1.0
            val common = ta.toSet().intersect(tb.toSet()).size.toDouble()
            val jaccard = common / (ta.toSet() + tb.toSet()).size
            // One title being the other plus a subtitle is a good sign, but a weaker one than equality.
            val contained = if (sa.contains(sb) || sb.contains(sa)) 0.8 else 0.0
            return maxOf(jaccard, contained)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeMusicSheet(model: AnimeMusicScreenModel, onDismiss: () -> Unit) {
    val state by model.state.collectAsState()
    val player by MusicPlayer.state.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var video by remember { mutableStateOf<MusicTrack?>(null) }
    LaunchedEffect(Unit) { model.start() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Box(Modifier.fillMaxWidth().height(620.dp)) {
            AnimatedContent(
                targetState = expanded && player.track != null,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "music",
            ) { nowPlaying ->
                if (nowPlaying) {
                    NowPlaying(
                        player = player,
                        onCollapse = { expanded = false },
                        onWatch = { video = it },
                    )
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Header(state, onChange = model::startPicking)
                        Box(Modifier.weight(1f)) {
                            when {
                                state.loading -> Centered { CircularProgressIndicator() }
                                state.picking -> Picker(model, state)
                                state.failed -> Centered {
                                    Text("AnimeThemes ne répond pas. Réessaie dans un instant.", style = MaterialTheme.typography.bodyMedium)
                                }
                                state.tracks.isEmpty() -> Centered {
                                    Text("Aucune musique trouvée pour cette œuvre.", style = MaterialTheme.typography.bodyMedium)
                                }
                                else -> TrackList(state.tracks, player, onWatch = { video = it })
                            }
                        }
                        player.track?.let { MiniPlayer(player, onOpen = { expanded = true }) }
                    }
                }
            }
        }
    }

    video?.let { track ->
        MusicVideoDialog(track = track, onDismiss = { video = null })
    }
}

@Composable
private fun Header(state: AnimeMusicScreenModel.State, onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Musique", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            state.selected?.let {
                Text(
                    it.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!state.loading) TextButton(onClick = onChange) { Text("Changer d'œuvre") }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun Picker(model: AnimeMusicScreenModel, state: AnimeMusicScreenModel.State) {
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = model::setQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            singleLine = true,
            label = { Text("Titre de l'œuvre") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { model.submitQuery() }),
        )
        if (state.candidates.isEmpty()) {
            Centered { Text("Aucun résultat.", style = MaterialTheme.typography.bodyMedium) }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.candidates, key = { it.anilistId }) { anime ->
                    Row(
                        Modifier.fillMaxWidth().clickable { model.select(anime) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(anime.coverUrl, Modifier.size(48.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(anime.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(anime.year?.toString(), "${anime.themeCount} musiques").joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cover(url: String?, modifier: Modifier, shape: RoundedCornerShape = RoundedCornerShape(10.dp)) {
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun TrackList(tracks: List<MusicTrack>, player: MusicPlayer.State, onWatch: (MusicTrack) -> Unit) {
    val context = LocalContext.current
    val playable = remember(tracks) { tracks.filter { it.playable } }
    val sections = remember(tracks) {
        listOf(
            "Openings" to tracks.filter { it.type == "OP" },
            "Endings" to tracks.filter { it.type == "ED" },
            "Inserts et OST" to tracks.filter { it.type != "OP" && it.type != "ED" },
        ).filter { it.second.isNotEmpty() }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        sections.forEach { (label, list) ->
            item(key = "h_$label") {
                Text(
                    label,
                    modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(list, key = { it.id }) { track ->
                val current = player.track?.id == track.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = track.playable) {
                            if (current) MusicPlayer.toggle() else MusicPlayer.play(context, playable, playable.indexOf(track))
                        }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Cover(track.coverUrl, Modifier.size(56.dp))
                        if (current) {
                            Box(
                                Modifier.matchParentSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (player.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(track.slug, track.artist).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (track.videoUrl != null) {
                        IconButton(onClick = { onWatch(track) }) {
                            Icon(Icons.Outlined.Videocam, contentDescription = "Voir le clip")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(player: MusicPlayer.State, onOpen: () -> Unit) {
    val track = player.track ?: return
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().clickable(onClick = onOpen),
    ) {
        Column {
            val progress = if (player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0f
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(2.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(track.coverUrl, Modifier.size(44.dp), RoundedCornerShape(8.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (player.failed) "Lecture impossible" else listOfNotNull(track.slug, track.artist).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (player.preparing) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                } else {
                    IconButton(onClick = MusicPlayer::toggle) {
                        Icon(if (player.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (player.playing) "Pause" else "Lecture")
                    }
                }
                IconButton(onClick = MusicPlayer::stop) { Icon(Icons.Outlined.Close, contentDescription = "Arrêter") }
            }
        }
    }
}

@Composable
private fun NowPlaying(player: MusicPlayer.State, onCollapse: () -> Unit, onWatch: (MusicTrack) -> Unit) {
    val track = player.track ?: return
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val total = player.durationMs.coerceAtLeast(1)
    val shown = if (dragging) dragValue else player.positionMs.toFloat()

    Column(
        Modifier.fillMaxSize().padding(horizontal = 28.dp).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCollapse) { Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Réduire") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Lecture en cours", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(track.animeTitle, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(48.dp))
        }
        Spacer(Modifier.height(8.dp))
        Cover(
            track.coverUrl,
            Modifier.fillMaxWidth(0.62f).aspectRatio(1f).shadow(18.dp, RoundedCornerShape(20.dp)),
            RoundedCornerShape(20.dp),
        )
        Spacer(Modifier.height(22.dp))
        Column(Modifier.fillMaxWidth()) {
            Text(track.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(track.artist, track.slug).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(10.dp))
        Slider(
            value = shown.coerceIn(0f, total.toFloat()),
            onValueChange = {
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                MusicPlayer.seekTo(dragValue.toInt())
                dragging = false
            },
            valueRange = 0f..total.toFloat(),
            enabled = !player.preparing && !player.failed,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(shown.toInt()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(clock(player.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            IconButton(onClick = MusicPlayer::previous, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Outlined.SkipPrevious, contentDescription = "Précédent", modifier = Modifier.size(32.dp))
            }
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(onClick = MusicPlayer::toggle),
                contentAlignment = Alignment.Center,
            ) {
                if (player.preparing) {
                    CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(
                        if (player.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (player.playing) "Pause" else "Lecture",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(38.dp),
                    )
                }
            }
            IconButton(onClick = MusicPlayer::next, enabled = player.hasNext, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Outlined.SkipNext, contentDescription = "Suivant", modifier = Modifier.size(32.dp))
            }
        }
        if (player.failed) {
            Spacer(Modifier.height(8.dp))
            Text("Lecture impossible pour ce titre.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(12.dp))
        if (track.videoUrl != null) {
            OutlinedButton(onClick = { onWatch(track) }) {
                Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Voir le clip")
            }
        }
    }
}

@Composable
private fun MusicVideoDialog(track: MusicTrack, onDismiss: () -> Unit) {
    val url = track.videoUrl ?: return
    // The sound of the clip replaces the one of the player.
    LaunchedEffect(url) { MusicPlayer.pause() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = MaterialTheme.colorScheme.scrim, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).align(Alignment.Center),
                    factory = { context ->
                        VideoView(context).apply {
                            val controller = MediaController(context)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setVideoURI(Uri.parse(url))
                            setOnPreparedListener { it.start() }
                        }
                    },
                    onRelease = { it.stopPlayback() },
                )
                Column(Modifier.align(Alignment.TopStart).padding(16.dp)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
                    Text("${track.animeTitle} · ${track.slug}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f))
                }
                IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Fermer", tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

private fun clock(ms: Int): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

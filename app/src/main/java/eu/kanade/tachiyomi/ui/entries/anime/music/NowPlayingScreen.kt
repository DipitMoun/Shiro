package eu.kanade.tachiyomi.ui.entries.anime.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import coil3.compose.AsyncImage
import eu.kanade.presentation.browse.posterTint
import eu.kanade.tachiyomi.data.music.Lyrics
import eu.kanade.tachiyomi.data.music.LyricsClient
import eu.kanade.tachiyomi.data.music.MusicPlayer
import eu.kanade.tachiyomi.data.music.MusicTrack
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private val Muted = Color.White.copy(alpha = 0.72f)
private val Fallback = Color(0xFF4A3F5C)
private const val PREVIEW_LINES = 5

/** "Opening 1", "Ending 2", "Insert" */
internal fun themeLabel(track: MusicTrack): String {
    val number = track.slug.filter(Char::isDigit)
    val kind = when (track.type) {
        "OP" -> "Opening"
        "ED" -> "Ending"
        else -> "Insert"
    }
    return if (number.isNotEmpty()) "$kind $number" else kind
}

/**
 * The full screen of the song being played: big cover, title, progress, controls, then the
 * lyrics card further down. The colours come from the cover; the screen is always dark, like the
 * cover it is built around.
 */
@Composable
internal fun NowPlayingDialog(player: MusicPlayer.State, onCollapse: () -> Unit, onWatch: (MusicTrack) -> Unit) {
    val track = player.track ?: return
    var showLyrics by remember { mutableStateOf(false) }
    val tint = rememberCoverTint(track.coverUrl)
    val lyrics = rememberLyrics(track)

    Dialog(
        onDismissRequest = onCollapse,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(Modifier.fillMaxSize().background(backdrop(tint))) {
                NowPlayingContent(
                    player = player,
                    track = track,
                    tint = tint,
                    lyrics = lyrics,
                    onCollapse = onCollapse,
                    onWatch = onWatch,
                    onShowLyrics = { showLyrics = true },
                )
            }
        }
    }

    if (showLyrics && lyrics != null) {
        LyricsDialog(player = player, track = track, lyrics = lyrics, tint = tint, onClose = { showLyrics = false })
    }
}

@Composable
private fun rememberCoverTint(url: String?): Color {
    val context = LocalContext.current
    val tint by produceState<Color?>(null, url) {
        value = url?.let { posterTint(context, it, dark = true) }
    }
    return tint ?: Fallback
}

/** Lyrics of the track, looked up once the duration is known (to tell a TV size from the full song). */
@Composable
private fun rememberLyrics(track: MusicTrack): Lyrics? {
    val client = LyricsClient.shared
    val lyrics by produceState(client.cached(track), track.id) {
        if (client.known(track)) return@produceState
        val duration = withTimeoutOrNull(4_000) {
            MusicPlayer.state.first { it.track?.id == track.id && it.durationMs > 0 }.durationMs
        } ?: 0
        value = client.lyricsFor(track, duration)
    }
    return lyrics
}

private fun backdrop(tint: Color) = Brush.verticalGradient(
    0f to lerp(tint, Color.Black, 0.15f),
    0.55f to lerp(tint, Color.Black, 0.6f),
    1f to lerp(tint, Color.Black, 0.82f),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NowPlayingContent(
    player: MusicPlayer.State,
    track: MusicTrack,
    tint: Color,
    lyrics: Lyrics?,
    onCollapse: () -> Unit,
    onWatch: (MusicTrack) -> Unit,
    onShowLyrics: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCollapse, modifier = Modifier.padding(start = 0.dp)) {
                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Réduire", modifier = Modifier.size(30.dp))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(themeLabel(track), style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1)
                Text(
                    track.animeTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (track.videoUrl != null) {
                IconButton(onClick = { onWatch(track) }) {
                    Icon(Icons.Outlined.Videocam, contentDescription = "Voir le clip")
                }
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .shadow(24.dp, RoundedCornerShape(8.dp))
                .clip(RoundedCornerShape(8.dp))
                .background(lerp(tint, Color.Black, 0.4f)),
        ) {
            if (track.coverUrl != null) {
                AsyncImage(
                    model = track.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = Muted,
                    modifier = Modifier.align(Alignment.Center).size(64.dp),
                )
            }
        }

        // The line being sung, between the cover and the title, when the lyrics are synced.
        val current = lyrics?.currentIndex(player.positionMs) ?: -1
        Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 20.dp), contentAlignment = Alignment.CenterStart) {
            lyrics?.lines?.getOrNull(current)?.let {
                Text(it.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
            }
        }

        Text(
            track.title,
            fontSize = 24.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth().basicMarquee(),
        )
        Text(
            track.artist ?: themeLabel(track),
            fontSize = 16.sp,
            color = Muted,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth().basicMarquee(),
        )

        Spacer(Modifier.height(20.dp))
        SeekBar(player)

        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = MusicPlayer::previous,
                modifier = Modifier.size(56.dp),
                colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
            ) {
                Icon(Icons.Outlined.SkipPrevious, contentDescription = "Précédent", modifier = Modifier.size(40.dp))
            }
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Color.White).clickable(onClick = MusicPlayer::toggle),
                contentAlignment = Alignment.Center,
            ) {
                if (player.preparing) {
                    CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp, color = Color.Black)
                } else {
                    Icon(
                        if (player.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (player.playing) "Pause" else "Lecture",
                        tint = Color.Black,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            IconButton(
                onClick = MusicPlayer::next,
                enabled = player.hasNext,
                modifier = Modifier.size(56.dp),
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = Color.White,
                    disabledContentColor = Color.White.copy(alpha = 0.35f),
                ),
            ) {
                Icon(Icons.Outlined.SkipNext, contentDescription = "Suivant", modifier = Modifier.size(40.dp))
            }
        }
        if (player.failed) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Lecture impossible pour ce titre.",
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        Spacer(Modifier.height(32.dp))
        if (lyrics != null) {
            LyricsPreviewCard(lyrics = lyrics, current = current, tint = tint, onShowAll = onShowLyrics)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Thin progress line with a small round handle; tap or drag to move in the song. */
@Composable
private fun SeekBar(player: MusicPlayer.State) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val total = player.durationMs.coerceAtLeast(1)
    val enabled = !player.preparing && !player.failed && player.durationMs > 0
    val fraction = if (dragging) dragFraction else (player.positionMs.toFloat() / total).coerceIn(0f, 1f)

    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().height(24.dp)) {
            val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(enabled, total) {
                        if (!enabled) return@pointerInput
                        detectTapGestures { offset ->
                            MusicPlayer.seekTo(((offset.x / widthPx).coerceIn(0f, 1f) * total).toInt())
                        }
                    }
                    .pointerInput(enabled, total) {
                        if (!enabled) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                MusicPlayer.seekTo((dragFraction * total).toInt())
                                dragging = false
                            },
                            onDragCancel = { dragging = false },
                        ) { change, _ ->
                            dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                        }
                    },
            ) {
                val y = size.height / 2
                val track = 4.dp.toPx()
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.3f),
                    topLeft = Offset(0f, y - track / 2),
                    size = Size(size.width, track),
                    cornerRadius = CornerRadius(track / 2),
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(0f, y - track / 2),
                    size = Size(size.width * fraction, track),
                    cornerRadius = CornerRadius(track / 2),
                )
                drawCircle(Color.White, radius = (if (dragging) 8.dp else 6.dp).toPx(), center = Offset(size.width * fraction, y))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clockOf((fraction * total).toInt()), style = MaterialTheme.typography.labelSmall, color = Muted)
            Text(clockOf(player.durationMs), style = MaterialTheme.typography.labelSmall, color = Muted)
        }
    }
}

@Composable
private fun LyricsPreviewCard(lyrics: Lyrics, current: Int, tint: Color, onShowAll: () -> Unit) {
    val start = if (lyrics.synced) current.coerceAtLeast(0).coerceAtMost((lyrics.lines.size - PREVIEW_LINES).coerceAtLeast(0)) else 0
    val shown = lyrics.lines.drop(start).take(PREVIEW_LINES)
    val lineColor = lerp(tint, Color.White, 0.7f)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = lerp(tint, Color.Black, 0.2f),
        contentColor = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("Aperçu des paroles", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            shown.forEachIndexed { i, line ->
                Text(
                    line.text,
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (lyrics.synced && start + i == current) Color.White else lineColor,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onShowAll,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
            ) {
                Text("Afficher les paroles", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Every line. Synced lyrics follow the song: sung lines are white, the coming ones darker, and a
 * tap on a line jumps there.
 */
@Composable
private fun LyricsDialog(player: MusicPlayer.State, track: MusicTrack, lyrics: Lyrics, tint: Color, onClose: () -> Unit) {
    val listState = rememberLazyListState()
    val current = lyrics.currentIndex(player.positionMs)
    val upcoming = lerp(tint, Color.Black, 0.5f)

    LaunchedEffect(current) {
        if (current >= 0 && !listState.isScrollInProgress) {
            listState.animateScrollToItem((current - 2).coerceAtLeast(0))
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize().background(lerp(tint, Color.Black, 0.1f)).statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Fermer les paroles", modifier = Modifier.size(30.dp))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(track.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        track.artist?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1) }
                    }
                    Spacer(Modifier.width(48.dp))
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                ) {
                    itemsIndexed(lyrics.lines) { index, line ->
                        val time = line.timeMs
                        Text(
                            line.text,
                            fontSize = 26.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (!lyrics.synced || index <= current) Color.White else upcoming,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (time != null) {
                                        Modifier.clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { MusicPlayer.seekTo(time) }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(vertical = 8.dp),
                        )
                    }
                    item {
                        Text(
                            "Paroles : LRCLIB",
                            style = MaterialTheme.typography.labelSmall,
                            color = Muted,
                            modifier = Modifier.padding(top = 24.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun clockOf(ms: Int): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

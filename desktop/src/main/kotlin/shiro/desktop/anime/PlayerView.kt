package shiro.desktop.anime

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.animesource.model.Video
import kotlinx.coroutines.delay
import org.openani.mediamp.PlaybackState
import org.openani.mediamp.compose.MediampPlayerSurface
import org.openani.mediamp.compose.rememberMediampPlayer
import org.openani.mediamp.features.AudioLevelController
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.source.MediaExtraFiles
import org.openani.mediamp.source.Subtitle
import org.openani.mediamp.source.UriMediaData
import shiro.desktop.ui.PlayerIcons
import shiro.desktop.ui.ShiroPalette

/** What the built-in player is asked to play. */
data class NowPlaying(
    val video: Video,
    val title: String,
    val episode: String?,
    val startAtMs: Long,
    val onProgress: (positionMs: Long, durationMs: Long) -> Unit,
)

private val Speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/**
 * The built-in player, over the whole window like the mobile player activity: the video,
 * then on mouse move the title bar, the centre play button and the seek bar.
 * Keys: space or K pauses, arrows seek 10 s and change the volume, F toggles full screen,
 * Escape leaves full screen then the player.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerView(
    now: NowPlaying,
    fullscreen: Boolean,
    onFullscreen: (Boolean) -> Unit,
    onClose: () -> Unit,
    onOpenExternally: (() -> Unit)?,
) {
    val player = rememberMediampPlayer()
    val state by player.playbackState.collectAsState()
    val position by player.currentPositionMillis.collectAsState()
    val properties by player.mediaProperties.collectAsState()
    val duration = properties?.durationMillis ?: 0L
    val speed = remember(player) { player.features[PlaybackSpeed] }
    val audio = remember(player) { player.features[AudioLevelController] }
    val volume by (audio?.volume ?: remember { kotlinx.coroutines.flow.MutableStateFlow(100f) }).collectAsState()
    var speedValue by remember { mutableStateOf(1f) }
    var controls by remember { mutableStateOf(true) }
    var lastMove by remember { mutableStateOf(System.currentTimeMillis()) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    val focus = remember { FocusRequester() }
    val progress by rememberUpdatedState(now.onProgress)

    LaunchedEffect(now) {
        player.setMediaData(now.toMediaData(), playWhenReady = true, startPositionMillis = now.startAtMs)
    }
    // Progress goes to the library every few seconds and once more on close, like Android.
    LaunchedEffect(player) {
        while (true) {
            delay(5_000)
            val d = player.mediaProperties.value?.durationMillis ?: 0L
            if (d > 0) progress(player.currentPositionMillis.value, d)
        }
    }
    DisposableEffect(player) {
        onDispose {
            val d = player.mediaProperties.value?.durationMillis ?: 0L
            if (d > 0) progress(player.currentPositionMillis.value, d)
        }
    }
    LaunchedEffect(lastMove, state) {
        controls = true
        if (state == PlaybackState.PLAYING) {
            delay(2_500)
            controls = false
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPositionMillis.value + deltaMs).coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        player.seekTo(target)
        lastMove = System.currentTimeMillis()
    }

    fun togglePause() {
        if (state == PlaybackState.PLAYING) player.pause() else player.resume()
        lastMove = System.currentTimeMillis()
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.Spacebar, Key.K -> togglePause()
                    Key.DirectionLeft, Key.J -> seekBy(-10_000)
                    Key.DirectionRight, Key.L -> seekBy(10_000)
                    Key.DirectionUp -> audio?.volumeUp(5f)
                    Key.DirectionDown -> audio?.volumeDown(5f)
                    Key.F -> onFullscreen(!fullscreen)
                    Key.M -> audio?.let { it.setMute(!it.isMute.value) }
                    Key.Escape -> if (fullscreen) onFullscreen(false) else onClose()
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .onPointerEvent(PointerEventType.Move) { lastMove = System.currentTimeMillis() },
    ) {
        MediampPlayerSurface(player, Modifier.fillMaxSize())

        // A click on the picture pauses, as in desktop players.
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { togglePause() },
            ),
        )

        if (state == PlaybackState.PAUSED_BUFFERING || state == PlaybackState.CREATED || (state == PlaybackState.READY && position == 0L)) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(44.dp), strokeWidth = 3.dp, color = Color.White)
        }
        if (state == PlaybackState.ERROR) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Cette vidéo ne se lit pas.", color = Color.White, fontSize = 16.sp)
                Text("Le lecteur peut avoir expiré : essayez un autre lecteur de l'épisode.", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                if (onOpenExternally != null) {
                    TextButton(onClick = onOpenExternally) { Text("Ouvrir dans un lecteur externe", color = Color.White) }
                }
            }
        }

        AnimatedVisibility(controls || state != PlaybackState.PLAYING, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                // Title bar.
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Fermer le lecteur", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(now.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        now.episode?.let { Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    if (onOpenExternally != null) {
                        TextButton(onClick = onOpenExternally) { Text("Lecteur externe", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp) }
                    }
                }

                // Centre: back 10 s, play or pause, forward 10 s.
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundButton(PlayerIcons.Replay10, "Reculer de 10 secondes", 52) { seekBy(-10_000) }
                    RoundButton(
                        if (state == PlaybackState.PLAYING) PlayerIcons.Pause else Icons.Filled.PlayArrow,
                        if (state == PlaybackState.PLAYING) "Pause" else "Lecture",
                        72,
                    ) { togglePause() }
                    RoundButton(PlayerIcons.Forward10, "Avancer de 10 secondes", 52) { seekBy(10_000) }
                }

                // Seek bar and the right-hand controls.
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                        .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp),
                ) {
                    val shown = seeking ?: if (duration > 0) position.toFloat() / duration else 0f
                    Slider(
                        value = shown.coerceIn(0f, 1f),
                        onValueChange = { seeking = it; lastMove = System.currentTimeMillis() },
                        onValueChangeFinished = {
                            seeking?.let { if (duration > 0) player.seekTo((it * duration).toLong()) }
                            seeking = null
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = ShiroPalette.Seal,
                            activeTrackColor = ShiroPalette.Seal,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                        ),
                        modifier = Modifier.fillMaxWidth().height(28.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val at = seeking?.let { (it * duration).toLong() } ?: position
                        Text("${clock(at)} / ${clock(duration)}", color = Color.White, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        if (audio != null) {
                            Icon(PlayerIcons.Volume, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Slider(
                                value = (volume / audio.maxVolume).coerceIn(0f, 1f),
                                onValueChange = { audio.setVolume(it * audio.maxVolume) },
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                                modifier = Modifier.width(110.dp).height(24.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                        }
                        if (speed != null) {
                            Text(
                                if (speedValue == 1f) "Vitesse 1x" else "Vitesse ${speedValue}x",
                                color = Color.White,
                                fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                                    speedValue = Speeds[(Speeds.indexOf(speedValue) + 1) % Speeds.size]
                                    speed.set(speedValue)
                                }.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        IconButton(onClick = { onFullscreen(!fullscreen) }) {
                            Icon(
                                if (fullscreen) PlayerIcons.FullscreenExit else PlayerIcons.Fullscreen,
                                contentDescription = if (fullscreen) "Quitter le plein écran" else "Plein écran",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size((size * 0.55f).dp))
    }
}

private fun NowPlaying.toMediaData() = UriMediaData(
    video.videoUrl,
    video.headers?.associate { (name, value) -> name to value }.orEmpty(),
    MediaExtraFiles(video.subtitleTracks.map { Subtitle(it.url, null, null, it.lang) }),
    PlayerOptions.forStream + video.mpvArgs.map { (key, value) -> "$key=$value" },
)

/** 0:42, 12:05, 1:02:33. */
internal fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** mpv options given with every file (loadfile per-file options). */
internal object PlayerOptions {
    val forStream: List<String> = emptyList()
}

package eu.kanade.tachiyomi.ui.player.clip

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import eu.kanade.presentation.player.components.PlayerSheet
import eu.kanade.presentation.theme.playerRippleConfiguration
import eu.kanade.tachiyomi.data.media.MediaEngine
import eu.kanade.tachiyomi.data.social.story.ThemeVideo
import eu.kanade.tachiyomi.ui.player.controls.LocalPlayerButtonsClickEvent
import eu.kanade.tachiyomi.ui.player.controls.MiddlePlayerControls
import eu.kanade.tachiyomi.ui.player.controls.TopLeftPlayerControls
import eu.kanade.tachiyomi.ui.player.controls.components.ControlsButton
import eu.kanade.tachiyomi.ui.player.controls.components.SeekbarWithTimers
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.PlaybackSpeedSheet
import eu.kanade.tachiyomi.ui.player.controls.playerControlsEnterAnimationSpec
import eu.kanade.tachiyomi.ui.player.controls.playerControlsExitAnimationSpec
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import tachiyomi.presentation.core.components.material.padding

/** Label of a file in the quality list: "480p", with "(crédits)" when the credits are in the picture. */
private fun ThemeVideo.label(): String {
    val base = height?.let { "${it}p" } ?: "Original"
    return if (noCredits) base else "$base (crédits)"
}

/**
 * The clip player, built from the pieces of the native player (seek bar with timers, round play
 * button, top bar, speed sheet) so a clip looks and behaves like an episode. It starts on the
 * lightest file of [videos] so the picture comes at once, and the quality can be raised or lowered
 * while it plays: the position and the pause state are kept.
 */
@Composable
fun ClipPlayer(
    title: String,
    subtitle: String,
    videos: List<ThemeVideo>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (videos.isEmpty()) return
    val context = LocalContext.current
    val player = remember { MediaEngine.newPlayer(context, video = true) }

    var selected by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }
    var controlsShown by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var positionSec by remember { mutableFloatStateOf(0f) }
    var durationSec by remember { mutableFloatStateOf(0f) }
    var bufferedSec by remember { mutableFloatStateOf(0f) }
    var seeking by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<ClipSheet>(ClipSheet.None) }
    var resetControls by remember { mutableStateOf(true) }
    var seekFlash by remember { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationSec = player.duration.coerceAtLeast(0) / 1000f
                    failed = false
                }
                if (playbackState == Player.STATE_ENDED) {
                    paused = true
                    controlsShown = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
                buffering = false
            }
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(videos[0].link))
        player.prepare()
        player.playWhenReady = true
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Position, length and read-ahead, as the native seek bar shows them.
    LaunchedEffect(player) {
        while (true) {
            if (!seeking) positionSec = player.currentPosition.coerceAtLeast(0) / 1000f
            bufferedSec = player.bufferedPosition.coerceAtLeast(0) / 1000f
            if (durationSec <= 0f && player.duration > 0) durationSec = player.duration / 1000f
            delay(250)
        }
    }
    LaunchedEffect(paused) { player.playWhenReady = !paused }
    LaunchedEffect(speed) { player.setPlaybackSpeed(speed) }
    // The controls leave by themselves while it plays, as in the native player.
    LaunchedEffect(controlsShown, paused, seeking, resetControls, sheet) {
        if (controlsShown && !paused && !seeking && sheet == ClipSheet.None) {
            delay(4_000)
            controlsShown = false
        }
    }
    LaunchedEffect(seekFlash) {
        if (seekFlash != null) {
            delay(700)
            seekFlash = null
        }
    }

    fun seekBy(deltaSec: Int) {
        val target = (player.currentPosition + deltaSec * 1000L).coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        positionSec = target / 1000f
        seekFlash = if (deltaSec > 0) "+$deltaSec s" else "$deltaSec s"
        if (player.playbackState == Player.STATE_ENDED) paused = false
    }

    fun selectQuality(index: Int) {
        if (index == selected) return
        // Same moment, other file: the picture changes without going back to the start.
        val at = player.currentPosition
        selected = index
        buffering = true
        failed = false
        player.setMediaItem(MediaItem.fromUri(videos[index].link), at)
        player.prepare()
        player.playWhenReady = !paused
    }

    val overlay by animateFloatAsState(
        if (controlsShown) .8f else 0f,
        animationSpec = playerControlsExitAnimationSpec(),
        label = "clip_controls_overlay",
    )

    CompositionLocalProvider(
        LocalRippleConfiguration provides playerRippleConfiguration,
        LocalPlayerButtonsClickEvent provides { resetControls = !resetControls },
        LocalContentColor provides Color.White,
        LocalLayoutDirection provides LayoutDirection.Ltr,
    ) {
        Box(modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = player
                    }
                },
                onRelease = { it.player = null },
            )

            // Tap: show or hide the controls. Double tap on a side: ten seconds back or forward.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { controlsShown = !controlsShown },
                            onDoubleTap = { offset -> seekBy(if (offset.x < size.width / 2) -10 else 10) },
                        )
                    },
            )

            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            Pair(0f, Color.Black),
                            Pair(.2f, Color.Transparent),
                            Pair(.7f, Color.Transparent),
                            Pair(1f, Color.Black),
                        ),
                        alpha = overlay,
                    ),
            )

            seekFlash?.let {
                Text(
                    it,
                    modifier = Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }

            Column(
                Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = MaterialTheme.padding.medium),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsShown,
                    enter = fadeIn(playerControlsEnterAnimationSpec()),
                    exit = fadeOut(playerControlsExitAnimationSpec()),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TopLeftPlayerControls(
                            animeTitle = title,
                            mediaTitle = subtitle,
                            onTitleClick = {},
                            onBackClick = onClose,
                            modifier = Modifier.weight(1f),
                        )
                        // Only when the clip exists in several qualities.
                        if (videos.size > 1) {
                            ControlsButton(
                                icon = Icons.Default.HighQuality,
                                title = videos[selected].label(),
                                onClick = { sheet = ClipSheet.Quality },
                            )
                        }
                        ControlsButton(
                            icon = Icons.Default.Speed,
                            title = if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x",
                            onClick = { sheet = ClipSheet.Speed },
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsShown,
                    enter = fadeIn(playerControlsEnterAnimationSpec()),
                    exit = fadeOut(playerControlsExitAnimationSpec()),
                ) {
                    SeekbarWithTimers(
                        playerPosition = positionSec,
                        seekPosition = 0f,
                        isGestureSeeking = false,
                        isSeeking = seeking,
                        duration = durationSec.coerceAtLeast(1f),
                        readAheadValue = bufferedSec,
                        onValueChange = {
                            seeking = true
                            positionSec = it
                        },
                        onValueChangeFinished = {
                            player.seekTo((it * 1000).toLong())
                            positionSec = it
                            seeking = false
                        },
                        timersInverted = false to false,
                        positionTimerOnClick = {},
                        durationTimerOnCLick = {},
                        chapters = persistentListOf(),
                        modifier = Modifier.padding(bottom = MaterialTheme.padding.medium),
                    )
                }
            }

            MiddlePlayerControls(
                hasPrevious = true,
                onSkipPrevious = { seekBy(-10) },
                isLoading = buffering,
                isLoadingEpisode = false,
                controlsShown = controlsShown,
                areControlsLocked = false,
                showLoadingCircle = true,
                paused = paused,
                gestureSeekAmount = null,
                onPlayPauseClick = {
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0)
                        paused = false
                    } else {
                        paused = !paused
                    }
                },
                hasNext = true,
                onSkipNext = { seekBy(10) },
                previousIcon = Icons.Filled.Replay10,
                nextIcon = Icons.Filled.Forward10,
                enter = fadeIn(playerControlsEnterAnimationSpec()),
                exit = fadeOut(playerControlsExitAnimationSpec()),
                modifier = Modifier.align(Alignment.Center),
            )

            if (failed) {
                Text(
                    "Lecture impossible. Essaie une autre qualité.",
                    modifier = Modifier.align(Alignment.Center).padding(top = 120.dp),
                    color = Color.White,
                )
            }

            when (sheet) {
                ClipSheet.Quality -> PlayerSheet(onDismissRequest = { sheet = ClipSheet.None }) {
                    Column(Modifier.padding(vertical = MaterialTheme.padding.medium)) {
                        Text(
                            "Qualité",
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.padding(
                                start = MaterialTheme.padding.medium,
                                bottom = MaterialTheme.padding.small,
                            ),
                        )
                        videos.forEachIndexed { index, video ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectQuality(index)
                                        sheet = ClipSheet.None
                                    }
                                    .padding(horizontal = MaterialTheme.padding.medium, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                            ) {
                                Box(Modifier.size(24.dp)) {
                                    if (index == selected) Icon(Icons.Default.Check, null)
                                }
                                Text(video.label(), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }

                ClipSheet.Speed -> PlaybackSpeedSheet(
                    speed = speed,
                    onSpeedChange = { speed = it },
                    onDismissRequest = { sheet = ClipSheet.None },
                )

                ClipSheet.None -> Unit
            }
        }
    }
}

private enum class ClipSheet { None, Quality, Speed }

package eu.kanade.tachiyomi.ui.social.story

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import eu.kanade.tachiyomi.data.media.MediaEngine

/**
 * The picture of a story: one ExoPlayer on the shared cache, started at [startMs], paused with the
 * story. [muted] drops the sound of the clip (the author's own sound replaces it). [onReady] gets the
 * length of the video once it is known; [onFailed] is called when it cannot be played.
 */
@Composable
internal fun StoryVideoSurface(
    uri: Uri,
    startMs: Long,
    paused: Boolean,
    muted: Boolean,
    onReady: (durationMs: Int) -> Unit,
    onFailed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(uri) { MediaEngine.newPlayer(context, video = true, handleFocus = !muted) }
    val pausedNow = rememberUpdatedState(paused)
    val ready = rememberUpdatedState(onReady)
    val failed = rememberUpdatedState(onFailed)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            private var announced = false

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !announced) {
                    announced = true
                    ready.value(player.duration.coerceAtLeast(0).toInt())
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                failed.value()
            }
        }
        player.addListener(listener)
        player.volume = if (muted) 0f else 1f
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setMediaItem(MediaItem.fromUri(uri), startMs)
        player.prepare()
        player.playWhenReady = !pausedNow.value
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(paused) { player.playWhenReady = !paused }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                this.player = player
            }
        },
        onRelease = { it.player = null },
    )
}

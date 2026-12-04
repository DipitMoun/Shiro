package eu.kanade.tachiyomi.ui.social.story

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import eu.kanade.tachiyomi.data.media.MediaEngine
import eu.kanade.tachiyomi.data.social.story.ThemePlayback
import eu.kanade.tachiyomi.data.social.story.ThemeRef
import eu.kanade.tachiyomi.data.social.story.ThemeResolver
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** What a story knows about its sound: the card texts, and whether the sound could be played. */
internal class ThemeSound(val playback: ThemePlayback?, val failed: Boolean, val totalMs: Int = 0)

/**
 * Plays the sound of [theme] while the composable is shown. The file is read through the shared
 * cache of [MediaEngine]: it starts as soon as the first bytes are there, seeks to the chosen
 * second without downloading what comes before, and is not downloaded again the next time.
 */
@Composable
internal fun rememberThemeSound(theme: ThemeRef?, paused: Boolean, enabled: Boolean = true): ThemeSound {
    val context = LocalContext.current
    val resolver = remember { ThemeResolver(uy.kohesive.injekt.Injekt.get<eu.kanade.tachiyomi.network.NetworkHelper>().client) }
    val playback by produceState<ThemePlayback?>(null, theme) {
        value = theme?.let { runCatching { resolver.resolve(it) }.getOrNull() }
    }
    val player = remember { MediaEngine.newPlayer(context, video = false) }
    var failed by remember(theme) { mutableStateOf(false) }
    var ready by remember(theme) { mutableStateOf(false) }
    var totalMs by remember(theme) { mutableIntStateOf(0) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    totalMs = player.duration.coerceAtLeast(0).toInt()
                    ready = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(playback, enabled) {
        val resolved = playback ?: return@LaunchedEffect
        if (!enabled || theme == null) return@LaunchedEffect
        val url = resolved.streamUrl
        if (url == null) {
            failed = true
            return@LaunchedEffect
        }
        player.setMediaItem(MediaItem.fromUri(url), theme.startSeconds * 1000L)
        player.prepare()
        player.playWhenReady = !paused
    }
    LaunchedEffect(paused, enabled) {
        player.playWhenReady = !paused && enabled
    }
    return ThemeSound(playback, failed, totalMs)
}

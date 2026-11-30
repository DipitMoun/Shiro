package eu.kanade.tachiyomi.ui.social.story

import android.content.Context
import android.media.MediaPlayer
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
import eu.kanade.tachiyomi.data.social.story.ThemePlayback
import eu.kanade.tachiyomi.data.social.story.ThemeRef
import eu.kanade.tachiyomi.data.social.story.ThemeResolver
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/** What a story knows about its sound: the card texts, and whether the sound could be played. */
internal class ThemeSound(val playback: ThemePlayback?, val failed: Boolean, val totalMs: Int = 0)

/**
 * Plays the sound of [theme] while the composable is shown. The android player cannot seek in a
 * stream whose length it does not know (what the audio files of AnimeThemes are), so the file is
 * brought to the cache first (a few hundred kilobytes) and played from there; it is a cache, never
 * kept as a copy: old files are dropped.
 */
@Composable
internal fun rememberThemeSound(theme: ThemeRef?, paused: Boolean, enabled: Boolean = true): ThemeSound {
    val context = LocalContext.current
    val resolver = remember { ThemeResolver(Injekt.get()) }
    val playback by produceState<ThemePlayback?>(null, theme) {
        value = theme?.let { runCatching { resolver.resolve(it) }.getOrNull() }
    }
    val player = remember { MediaPlayer() }
    var failed by remember(theme) { mutableStateOf(false) }
    var ready by remember(theme) { mutableStateOf(false) }
    var totalMs by remember(theme) { mutableIntStateOf(0) }

    LaunchedEffect(playback, enabled) {
        val resolved = playback ?: return@LaunchedEffect
        if (!enabled || theme == null) return@LaunchedEffect
        val url = resolved.streamUrl
        if (url == null) {
            failed = true
            return@LaunchedEffect
        }
        val file = ThemeCache.fetch(context, url)
        if (file == null) {
            failed = true
            return@LaunchedEffect
        }
        runCatching {
            player.reset()
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener {
                val duration = it.duration
                totalMs = duration
                val start = (theme.startSeconds * 1000).coerceAtMost((duration - 1_000).coerceAtLeast(0))
                if (start > 0) it.seekTo(start)
                ready = true
                if (!paused) it.start()
            }
            player.setOnErrorListener { _, _, _ -> failed = true; true }
            player.prepareAsync()
        }.onFailure { failed = true }
    }
    LaunchedEffect(paused, ready, enabled) {
        runCatching {
            if (!ready) return@runCatching
            if (paused || !enabled) player.pause() else if (!player.isPlaying) player.start()
        }
    }
    DisposableEffect(Unit) { onDispose { runCatching { player.release() } } }
    return ThemeSound(playback, failed, totalMs)
}

internal object ThemeCache {

    private const val MAX_BYTES = 16L * 1024 * 1024
    private const val KEEP_FILES = 8

    /** The file behind [url] in the cache, downloaded when it is not there yet. Null on failure. */
    suspend fun fetch(context: Context, url: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "themes").apply { mkdirs() }
            val target = File(dir, "t_" + url.hashCode().toUInt().toString(16) + ".audio")
            if (target.length() > 0) {
                target.setLastModified(System.currentTimeMillis())
                return@runCatching target
            }
            val temp = File(dir, target.name + ".part")
            Injekt.get<NetworkHelper>().client.newCall(GET(url)).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body
                if (body.contentLength() > MAX_BYTES) return@runCatching null
                temp.outputStream().use { out ->
                    var total = 0L
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_BYTES) return@runCatching null
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }
            if (!temp.renameTo(target)) return@runCatching null
            dir.listFiles { f -> f.name.endsWith(".audio") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(KEEP_FILES)
                ?.forEach { it.delete() }
            target
        }.getOrNull()
    }
}

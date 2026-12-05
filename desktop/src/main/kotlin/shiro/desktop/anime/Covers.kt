package shiro.desktop.anime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import shiro.desktop.ui.decodeImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Covers, fetched with the source's own client and headers: many sites refuse an image
 * request without their Referer. Kept on disk (100 MB) and the last 300 in memory.
 */
class Covers(cacheDir: File, private val fallback: OkHttpClient) {
    private val disk = Cache(File(cacheDir, "covers"), 100L * 1024 * 1024)
    private val clients = ConcurrentHashMap<Long, OkHttpClient>()
    private val memory = object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 300
    }

    fun cached(url: String): ImageBitmap? = synchronized(memory) { memory[url] }

    suspend fun load(source: AnimeSource?, url: String): ImageBitmap? = cached(url) ?: withContext(Dispatchers.IO) {
        val http = source as? AnimeHttpSource
        val client = if (http != null) {
            clients.getOrPut(http.id) { runCatching { http.client }.getOrDefault(fallback).newBuilder().cache(disk).build() }
        } else {
            fallback.newBuilder().cache(disk).build()
        }
        val request = Request.Builder().url(url).apply { runCatching { http?.headers }.getOrNull()?.let { headers(it) } }.build()
        runCatching {
            client.newCall(request).execute().use { if (it.isSuccessful) it.body.bytes() else null }
        }.getOrNull()?.let(::decodeImage)?.also { synchronized(memory) { memory[url] = it } }
    }
}

@Composable
fun rememberCover(covers: Covers, source: AnimeSource?, url: String?): State<ImageBitmap?> =
    produceState(url?.let(covers::cached), url) {
        if (url.isNullOrBlank() || value != null) return@produceState
        value = covers.load(source, url)
    }

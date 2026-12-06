package eu.kanade.tachiyomi.network

import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import okhttp3.Cache
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Desktop NetworkHelper: same public surface extensions use (client, cloudflareClient, defaultUserAgentProvider). */
actual class NetworkHelper(cacheDir: File) {
    val cookieJar: CookieJar = MemoryCookieJar()

    actual val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.MINUTES)
        .cache(Cache(File(cacheDir, "network_cache"), 5L * 1024 * 1024))
        .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))
        .build()

    @Deprecated("The regular client handles Cloudflare by default")
    val cloudflareClient: OkHttpClient = client

    actual fun defaultUserAgentProvider(): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
}

class MemoryCookieJar : CookieJar {
    private val store = java.util.concurrent.ConcurrentHashMap<String, MutableList<okhttp3.Cookie>>()
    override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
        val list = store.getOrPut(url.host) { java.util.Collections.synchronizedList(mutableListOf()) }
        cookies.forEach { c -> list.removeAll { it.name == c.name && it.path == c.path }; list.add(c) }
    }
    /** Drops the cookies kept for the host of [url]; returns how many went. */
    fun remove(url: okhttp3.HttpUrl): Int = store.remove(url.host)?.size ?: 0

    override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
        val now = System.currentTimeMillis()
        return store.values.flatMap { it.toList() }.filter { it.expiresAt > now && it.matches(url) }
    }
}

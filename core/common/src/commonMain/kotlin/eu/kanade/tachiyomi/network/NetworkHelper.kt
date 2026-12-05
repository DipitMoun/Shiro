package eu.kanade.tachiyomi.network

import okhttp3.OkHttpClient

/**
 * HTTP client shared by extensions and the app. Each platform builds it differently (Android
 * adds its cookie store and the Cloudflare WebView interceptor), extensions only see this.
 */
expect class NetworkHelper {
    val client: OkHttpClient

    fun defaultUserAgentProvider(): String
}

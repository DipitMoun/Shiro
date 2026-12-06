package eu.kanade.tachiyomi.data.multisource

import eu.kanade.tachiyomi.data.media.MediaDurationProbe
import eu.kanade.tachiyomi.data.multisource.resolver.WebViewMediaResolver

/** Android side of the multi-source adapter: WebView page resolution and ffprobe durations. */
class AndroidMultiSourceMedia : MultiSourceMedia {
    private val webViewResolver by lazy { WebViewMediaResolver() }

    override suspend fun resolvePage(pageUrl: String, headers: Map<String, String>): List<PageMedia> =
        webViewResolver.resolve(pageUrl, headers).map { PageMedia(it.url, it.headers) }

    override suspend fun probeDuration(url: String, headers: Map<String, String>): Long? =
        MediaDurationProbe.probeDuration(url, headers)
}

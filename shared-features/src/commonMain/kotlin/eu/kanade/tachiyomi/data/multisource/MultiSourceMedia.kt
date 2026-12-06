package eu.kanade.tachiyomi.data.multisource

/**
 * What the multi-source adapter needs from the platform: the videos an embedded player page loads
 * in a browser, and the duration of a video. Android uses its WebView and ffprobe; the desktop
 * registers its own (no browser resolution yet).
 */
interface MultiSourceMedia {
    /** Videos found while the page runs in a browser; empty when none or not supported. */
    suspend fun resolvePage(pageUrl: String, headers: Map<String, String>): List<PageMedia>

    /** Duration in seconds, null when it cannot be measured. */
    suspend fun probeDuration(url: String, headers: Map<String, String>): Long?
}

data class PageMedia(
    val url: String,
    val headers: Map<String, String>,
)

package shiro.desktop.shared

import eu.kanade.tachiyomi.data.multisource.MultiSourceMedia
import eu.kanade.tachiyomi.data.multisource.PageMedia

/**
 * The PC has no browser to run embedded player pages yet, and no ffprobe: sources whose videos
 * only appear in a browser give nothing, and durations are unknown (videos are kept).
 */
class DesktopMultiSourceMedia : MultiSourceMedia {
    override suspend fun resolvePage(pageUrl: String, headers: Map<String, String>): List<PageMedia> = emptyList()

    override suspend fun probeDuration(url: String, headers: Map<String, String>): Long? = null
}

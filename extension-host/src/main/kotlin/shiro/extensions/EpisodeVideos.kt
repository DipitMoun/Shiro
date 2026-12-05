package shiro.extensions

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Hoster.Companion.toHosterList
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.animesource.online.ParsedAnimeHttpSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.cancellation.CancellationException

/** One hoster of an episode and the videos it gave, ready to play (url set, headers set). */
data class HosterVideos(val name: String, val videos: List<Video>, val error: Throwable? = null)

/**
 * What the player needs for an episode, following the Android app (MultiSourceAnimeSource):
 * hosters when the extension declares them, else its plain video list; then every video
 * without a usable url goes through resolveVideo, then getVideoUrl.
 */
object EpisodeVideos {
    private val HOSTER_METHODS = setOf("getHosterList", "hosterListRequest", "hosterListParse")
    private const val HOSTER_TIMEOUT_MS = 30_000L

    suspend fun load(source: AnimeSource, episode: SEpisode): List<HosterVideos> {
        val hosters = if (supportsHosters(source)) {
            source.getHosterList(episode)
        } else {
            source.getVideoList(episode).toHosterList()
        }
        return coroutineScope {
            hosters.map { hoster ->
                async {
                    try {
                        val videos = withTimeout(HOSTER_TIMEOUT_MS) {
                            resolve(source, hoster.videoList ?: source.getVideoList(hoster))
                        }
                        HosterVideos(hoster.hosterName, videos)
                    } catch (e: CancellationException) {
                        if (e is kotlinx.coroutines.TimeoutCancellationException) HosterVideos(hoster.hosterName, emptyList(), e) else throw e
                    } catch (e: Throwable) {
                        HosterVideos(hoster.hosterName, emptyList(), e)
                    }
                }
            }.awaitAll()
        }
    }

    fun supportsHosters(source: AnimeSource): Boolean {
        if (source !is AnimeHttpSource) return true
        var current: Class<*> = source.javaClass
        while (current != ParsedAnimeHttpSource::class.java && current != AnimeHttpSource::class.java) {
            if (current.declaredMethods.any { it.name in HOSTER_METHODS }) return true
            current = current.superclass ?: return false
        }
        return false
    }

    private fun String.usable() = isNotBlank() && this != "null"

    private suspend fun resolve(source: AnimeSource, videos: List<Video>): List<Video> {
        val http = source as? AnimeHttpSource
        val sourceHeaders = http?.headers
        return videos.mapNotNull { video ->
            if (video.videoUrl.usable()) return@mapNotNull video.copy(headers = video.headers ?: sourceHeaders, initialized = true)
            if (http == null) return@mapNotNull null
            runCatching { http.resolveVideo(video) }.getOrNull()?.takeIf { it.videoUrl.usable() }?.let {
                return@mapNotNull it.copy(headers = it.headers ?: sourceHeaders, initialized = true)
            }
            runCatching { http.getVideoUrl(video) }.getOrNull()?.takeIf { it.usable() }?.let {
                video.copy(videoUrl = it, headers = video.headers ?: sourceHeaders, initialized = true)
            }
        }
    }
}

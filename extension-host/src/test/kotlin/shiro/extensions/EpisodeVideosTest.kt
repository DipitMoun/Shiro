package shiro.extensions

import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class EpisodeVideosTest {
    @TempDir lateinit var dir: File
    private val episode = SEpisode.create().apply { url = "/ep/1"; name = "Episode 1" }

    @BeforeEach
    fun injekt() {
        ExtensionHost(File(dir, "data"), File(dir, "cache"))
    }

    private abstract class Fake : AnimeHttpSource() {
        override val name = "Fake"
        override val baseUrl = "https://fake.example"
        override val lang = "fr"
        override val supportsLatest = false
        override suspend fun getPopularAnime(page: Int) = AnimesPage(emptyList(), false)
        override suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList) = AnimesPage(emptyList(), false)
    }

    private class WithHosters : Fake() {
        override suspend fun getHosterList(episode: SEpisode) = listOf(
            Hoster(hosterUrl = "u1", hosterName = "Uqload"),
            Hoster(hosterUrl = "u2", hosterName = "Broken"),
            Hoster(hosterName = "Ready", videoList = listOf(Video(videoUrl = "https://cdn/ready.m3u8", videoTitle = "Ready 720p"))),
        )

        override suspend fun getVideoList(hoster: Hoster): List<Video> = when (hoster.hosterName) {
            "Uqload" -> listOf(
                Video(videoUrl = "https://cdn/1080.m3u8", videoTitle = "Uqload 1080p"),
                Video(videoUrl = "null", videoTitle = "Uqload lazy", internalData = "token"),
            )
            else -> throw IllegalStateException("hoster down")
        }

        override suspend fun resolveVideo(video: Video): Video? =
            if (video.internalData == "token") video.copy(videoUrl = "https://cdn/resolved.m3u8") else video
    }

    private class VideosOnly : Fake() {
        override suspend fun getVideoList(episode: SEpisode) = listOf(Video(videoUrl = "https://cdn/direct.mp4", videoTitle = "Direct"))
    }

    @Test
    fun `hosters are listed in order with their resolved videos, a broken one keeps its error`() = runTest {
        val groups = EpisodeVideos.load(WithHosters(), episode)
        groups.map { it.name } shouldBe listOf("Uqload", "Broken", "Ready")
        groups[0].videos.map { it.videoUrl } shouldBe listOf("https://cdn/1080.m3u8", "https://cdn/resolved.m3u8")
        groups[0].videos.all { it.headers != null } shouldBe true
        groups[1].videos shouldBe emptyList()
        groups[1].error shouldNotBe null
        groups[2].videos.single().videoTitle shouldBe "Ready 720p"
    }

    @Test
    fun `an extension without hosters gives one group of videos`() = runTest {
        val groups = EpisodeVideos.load(VideosOnly(), episode)
        groups.single().name shouldBe Hoster.NO_HOSTER_LIST
        groups.single().videos.single().videoUrl shouldBe "https://cdn/direct.mp4"
    }
}

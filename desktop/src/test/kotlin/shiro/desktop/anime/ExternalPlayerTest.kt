package shiro.desktop.anime

import eu.kanade.tachiyomi.animesource.model.Track
import eu.kanade.tachiyomi.animesource.model.Video
import io.kotest.matchers.shouldBe
import okhttp3.Headers.Companion.headersOf
import org.junit.jupiter.api.Test
import java.io.File

class ExternalPlayerTest {
    private val video = Video(
        videoUrl = "https://cdn.example/ep1/index.m3u8",
        videoTitle = "Uqload 1080p",
        headers = headersOf("Referer", "https://uqload.example/", "User-Agent", "Mozilla/5.0 (X11, Linux)"),
        subtitleTracks = listOf(Track("https://cdn.example/fr.vtt", "Français")),
        mpvArgs = listOf("demuxer-max-bytes" to "50MiB"),
    )

    @Test
    fun `mpv gets every header on its own, subtitles and the extension's mpv options`() {
        ExternalPlayer.command(PlayerApp(PlayerKind.MPV, File("mpv")), video, "One Piece - Episode 1") shouldBe listOf(
            "mpv",
            "--force-media-title=One Piece - Episode 1",
            "--http-header-fields-append=Referer: https://uqload.example/",
            "--http-header-fields-append=User-Agent: Mozilla/5.0 (X11, Linux)",
            "--sub-file=https://cdn.example/fr.vtt",
            "--demuxer-max-bytes=50MiB",
            "https://cdn.example/ep1/index.m3u8",
        )
    }

    @Test
    fun `vlc only takes the referrer and the user agent`() {
        ExternalPlayer.command(PlayerApp(PlayerKind.VLC, File("vlc")), video, "One Piece - Episode 1") shouldBe listOf(
            "vlc",
            "--meta-title=One Piece - Episode 1",
            "--http-referrer=https://uqload.example/",
            "--http-user-agent=Mozilla/5.0 (X11, Linux)",
            "https://cdn.example/ep1/index.m3u8",
        )
    }

    @Test
    fun `mpv is preferred, found on the path or in the usual folders`() {
        val vlc = File("C:/Program Files/VideoLAN/VLC/vlc.exe")
        val mpv = File("C:/tools/mpv/mpv.exe")
        ExternalPlayer.find("Windows 11", "C:/tools/mpv;C:/Windows", emptyMap()) { it == vlc || it == mpv }
            .shouldBe(PlayerApp(PlayerKind.MPV, mpv))
        ExternalPlayer.find("Windows 11", "C:/Windows", emptyMap()) { it == vlc }
            .shouldBe(PlayerApp(PlayerKind.VLC, vlc))
        ExternalPlayer.find("Mac OS X", "/usr/bin", emptyMap()) { it.invariantSeparatorsPath == "/Applications/VLC.app/Contents/MacOS/VLC" }
            ?.kind shouldBe PlayerKind.VLC
        ExternalPlayer.find("Linux", "/usr/bin", emptyMap()) { false } shouldBe null
    }
}

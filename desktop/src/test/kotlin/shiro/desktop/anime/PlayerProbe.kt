package shiro.desktop.anime

import io.kotest.matchers.longs.shouldBeGreaterThan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.source.MediaExtraFiles
import org.openani.mediamp.source.UriMediaData
import java.io.File

/**
 * Plays local HLS samples through libmpv with no window (mpv uses vo=null until a surface
 * attaches). Needs the native runtime, so it only runs when SHIRO_PLAYER_SAMPLES points at
 * a folder with normal.m3u8, late.m3u8 (audio starting 7 s in, as some hosters serve) and
 * broken.m3u8 (audio declared AAC but undecodable) and mute.m3u8 (audio declared, no audio
 * packets at all: "0 channels", the Uqload stream that froze at 0:00).
 */
class PlayerProbe {
    private val dir = System.getenv("SHIRO_PLAYER_SAMPLES")?.let(::File)

    private fun positionAfterPlaying(file: File, options: List<String>): Long = runBlocking {
        val player = MediampPlayer(Unit, Dispatchers.Default)
        try {
            player.setMediaData(UriMediaData(file.absolutePath, emptyMap(), MediaExtraFiles.EMPTY, options), playWhenReady = true)
            withTimeoutOrNull(15_000) {
                while (player.currentPositionMillis.value < 3_000) delay(200)
            }
            player.currentPositionMillis.value
        } finally {
            player.close()
        }
    }

    @Test
    fun `a normal stream plays`() {
        assumeTrue(dir != null)
        positionAfterPlaying(File(dir, "normal.m3u8"), PlayerOptions.forStream) shouldBeGreaterThan 2_000L
    }

    @Test
    fun `a stream whose audio starts late still plays`() {
        assumeTrue(dir != null)
        positionAfterPlaying(File(dir, "late.m3u8"), PlayerOptions.forStream) shouldBeGreaterThan 2_000L
    }

    @Test
    fun `a stream whose audio cannot be decoded still plays the picture`() {
        assumeTrue(dir != null)
        positionAfterPlaying(File(dir, "broken.m3u8"), PlayerOptions.forStream) shouldBeGreaterThan 2_000L
    }

    @Test
    fun `a stream that declares audio but never sends any still plays the picture`() {
        assumeTrue(dir != null)
        positionAfterPlaying(File(dir, "mute.m3u8"), PlayerOptions.forStream) shouldBeGreaterThan 2_000L
    }
}

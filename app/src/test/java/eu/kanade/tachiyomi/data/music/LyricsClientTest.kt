package eu.kanade.tachiyomi.data.music

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LyricsClientTest {

    @Test
    fun `paroles synchronisees lues et triees`() {
        val lyrics = LyricsClient.parseSynced(
            "[00:17.12] premiere ligne\n[00:21.50]deuxieme\n[00:30.00][01:10.00] refrain\n[00:40.00]\n",
        )
        assertEquals(listOf(17_120, 21_500, 30_000, 70_000), lyrics.lines.map { it.timeMs })
        assertEquals("refrain", lyrics.lines[2].text)
        assertEquals(-1, lyrics.currentIndex(10_000))
        assertEquals(1, lyrics.currentIndex(25_000))
        assertEquals(3, lyrics.currentIndex(90_000))
    }

    @Test
    fun `titre TV size reconnu`() {
        assertEquals(1.0, LyricsClient.similarity("Gurenge", "Gurenge (TV Size)"))
        assertTrue(LyricsClient.similarity("Unravel", "Kaikai Kitan") < 0.5)
    }
}

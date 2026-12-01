package eu.kanade.tachiyomi.data.telegram

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TelegramGibberishTest {

    @Test
    fun `random identifiers are not works`() {
        assertTrue(TelegramFileHeuristics.isGibberish("5nfjur9"))
        assertTrue(TelegramFileHeuristics.isGibberish("a1b2c3d4"))
        assertTrue(TelegramFileHeuristics.isGenericTitle("5nfjur9"))
    }

    @Test
    fun `hex ids and bare numbers from the channel logs are junk`() {
        listOf("bbbdc4", "a8c8", "edef78", "4cbfdd", "6afbca", "152521", "198539", "854729")
            .forEach { assertTrue(TelegramFileHeuristics.isGibberish(it), it) }
    }

    @Test
    fun `real titles are kept`() {
        assertFalse(TelegramFileHeuristics.isGibberish("7seeds"))
        assertFalse(TelegramFileHeuristics.isGibberish("Mob Psycho 100"))
        assertFalse(TelegramFileHeuristics.isGibberish("Gachiakuta"))
        assertFalse(TelegramFileHeuristics.isGibberish("re0"))
        assertFalse(TelegramFileHeuristics.isGibberish("1984"))
        assertFalse(TelegramFileHeuristics.isGibberish("Cafe"))
        assertFalse(TelegramFileHeuristics.isGibberish("Dead"))
    }
}

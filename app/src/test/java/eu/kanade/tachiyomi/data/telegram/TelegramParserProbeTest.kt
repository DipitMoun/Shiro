package eu.kanade.tachiyomi.data.telegram

import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Cas réels relevés dans le journal de synchro du 30/11/2026. */
class TelegramParserProbeTest {

    private fun title(name: String, caption: String?, kind: TelegramTitleParser.Kind) =
        TelegramTitleParser.parse(name, caption, kind).title

    @Test
    fun `volumes written T10 do not create one work per volume`() {
        val doc = TelegramTitleParser.Kind.DOCUMENT
        assertEquals("Parallel Paradise", title("Parallel Paradise - T10.cbz", null, doc))
        assertEquals("Ichi the Witch", title("Ichi the Witch T07.cbz", null, doc))
        assertEquals("Akane-Banashi", title("T12 - Akane-Banashi.cbz", null, doc))
    }

    @Test
    fun `colour and ending mentions are not part of the title`() {
        val doc = TelegramTitleParser.Kind.DOCUMENT
        val video = TelegramTitleParser.Kind.VIDEO
        assertEquals("Jujutsu Kaisen", title("Jujutsu Kaisen FIN.cbz", null, doc))
        assertEquals("Jujutsu kaisen", title("Jujutsu kaisen - N&B 03.cbz", null, doc))
        assertEquals("Doctor lawyer", title("Doctor lawyer END.mp4", null, video))
    }

    @Test
    fun `all channels mention is stripped`() {
        val video = TelegramTitleParser.Kind.VIDEO
        assertEquals("GACHIAKUTA", title("", "GACHIAKUTA TOUTES LES CHAINES - 05", video))
        assertEquals("Gachiakuta", title("Gachiakuta - 05 VF TOUTES LES CHAINES.mp4", null, video))
    }

    @Test
    fun `episode number is read and removed from the title`() {
        val video = TelegramTitleParser.Kind.VIDEO
        val parsed = TelegramTitleParser.parse("Confidence Queen - 01 VOSTFR.mkv", null, video)
        assertEquals("Confidence Queen", parsed.title)
        assertEquals(1, parsed.episode)
    }
}

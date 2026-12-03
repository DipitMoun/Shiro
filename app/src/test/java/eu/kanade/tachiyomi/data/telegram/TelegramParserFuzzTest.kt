package eu.kanade.tachiyomi.data.telegram

import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * Aucun titre, même absurde, ne doit faire tourner le parseur longtemps : une expression régulière
 * qui explose bloque toute la synchronisation (un calcul de regex ne s'interrompt pas).
 */
class TelegramParserFuzzTest {

    private val tokens = listOf(
        "(", ")", "[", "]", " ", "  ", ".", "..", "-", " - ", ":", "'", "_", "a", "Ab", "One", "Piece",
        "1", "12", "2024", "T", "T01", "Tome", "Vol", "Chap", "Chapitre", "ch", "c12", "VF", "FR",
        "Digital", "1499px", "@chan", "「", "」", "Saison", "S01E02", "E", "x", "!", "?", "\n", "é", "漫画",
    )

    @Test
    fun `random titles are parsed fast`() {
        val random = Random(42)
        repeat(4000) { round ->
            val text = buildString { repeat(random.nextInt(5, 120)) { append(tokens[random.nextInt(tokens.size)]) } }
            for (kind in TelegramTitleParser.Kind.entries) {
                val start = System.nanoTime()
                TelegramTitleParser.parse("$text.cbz", text, kind)
                TelegramTitleParser.announcementLine(text)
                val ms = (System.nanoTime() - start) / 1_000_000
                if (ms > 300) fail<Unit>("lent ($ms ms, tour $round, $kind) : ${text.replace("\n", "\\n")}")
            }
        }
    }
}

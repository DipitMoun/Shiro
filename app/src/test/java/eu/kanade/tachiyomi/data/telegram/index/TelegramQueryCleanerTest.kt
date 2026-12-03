package eu.kanade.tachiyomi.data.telegram.index

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Cas tirés des œuvres non reconnues du canal de test (03/12/2026). */
class TelegramQueryCleanerTest {

    private fun primary(raw: String) = TelegramQueryCleaner.clean(raw).primary
    private fun alternatives(raw: String) = TelegramQueryCleaner.clean(raw).alternatives

    @Test
    fun `suffixes de canal retires`() {
        assertEquals("Omniscient Reader’s Viewpoint", primary("Omniscient Reader’s Viewpoint ( part 2 )"))
        assertEquals("Dragon Ball", primary("Dragon Ball - Tome"))
        assertEquals("Wolverine - Origins", primary("Wolverine - Origins - Partie"))
        assertEquals("X-Men Revolution", primary("X-Men Revolution. N art BD"))
        assertEquals("Cobra T.S.P", primary("Cobra T.S.P - Taifu Comics"))
        assertEquals("Naruto", primary("Naruto Edition collector 8 tomes"))
        assertEquals("Blackjack", primary("Blackjack (Deluxe) (Tezuka) N art BD FR"))
    }

    @Test
    fun `nom de fichier en tirets`() {
        assertEquals("rebirth of the eternal cultivator", primary("rebirth-of-the-eternal-cultivator-cchap"))
        assertEquals("le patron a de nouveau", primary("le-patron-a-de-nouveau"))
    }

    @Test
    fun `les titres a nombre restent entiers`() {
        assertEquals("Rue 150-1", primary("Rue 150-1"))
        assertEquals("Mob Psycho 100", primary("Mob Psycho 100"))
        assertEquals("X-Men Revolution", primary("X-Men Revolution"))
        assertEquals("Player Kill P.K", primary("Player Kill P.K"))
    }

    @Test
    fun `sous-titre et parentheses proposes, jamais imposes`() {
        val dice = TelegramQueryCleaner.clean("DICE – Le Cube Qui Change Tout")
        assertEquals("DICE – Le Cube Qui Change Tout", dice.primary)
        assertTrue("DICE" in dice.alternatives)
        assertTrue("THE NEW GATE" in alternatives("La Nouvelle Porte - (THE NEW GATE)"))
        assertEquals("La Nouvelle Porte", primary("La Nouvelle Porte - (THE NEW GATE)"))
        assertTrue(alternatives("Omniscient Reader’s Viewpoint ( part 2 )").isEmpty())
    }

    @Test
    fun `romanisation longue`() {
        assertEquals("Bakuon Rettou", TelegramQueryCleaner.romanize("Bakuon Rettô"))
        assertEquals("Saint Seiya - Saintia Shou", TelegramQueryCleaner.romanize("Saint Seiya - Saintia Shô"))
    }
}

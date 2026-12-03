package eu.kanade.tachiyomi.data.telegram

import eu.kanade.tachiyomi.data.telegram.parse.TelegramTitleParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Cas du journal du 01/12/2026 : séries éclatées, extensions dans le titre, restes de noms de fichiers. */
class TelegramParserFixesTest {

    private val doc = TelegramTitleParser.Kind.DOCUMENT
    private val video = TelegramTitleParser.Kind.VIDEO

    @Test
    fun `chapters written cNNN are read and removed from the title`() {
        listOf(
            "Overgeared c288" to ("Overgeared" to 288),
            "God of blackfield c12" to ("God of blackfield" to 12),
            "Giant Killing c477" to ("Giant Killing" to 477),
            "My Hero Academia c384" to ("My Hero Academia" to 384),
        ).forEach { (name, expected) ->
            val parsed = TelegramTitleParser.parse("$name.cbz", null, doc)
            assertEquals(expected.first, parsed.title, name)
            assertEquals(expected.second, parsed.chapterStart, name)
        }
    }

    @Test
    fun `comic extensions never stay in the title`() {
        assertEquals("Slam Dunk", TelegramTitleParser.parse("Slam Dunk T01.cbr", null, doc).title)
        assertEquals("Berserk", TelegramTitleParser.parse("Berserk T05.cb7", null, doc).title)
    }

    @Test
    fun `a chapter with no work name gives an empty title, never the file name`() {
        listOf("Chapitre 86.cbz", "Ch 12.cbz", "Chapitre 86 VF.cbz").forEach {
            assertEquals("", TelegramTitleParser.parse(it, null, doc).title, it)
        }
        assertEquals(86, TelegramTitleParser.parse("Chapitre 86.cbz", null, doc).chapterStart)
    }

    @Test
    fun `a trailing season word is not part of the title`() {
        assertEquals("Vincenzo", TelegramTitleParser.parse("Vincenzo Saison - 01.mkv", null, video).title)
    }

    @Test
    fun `scan release tails and team tags are not part of the title`() {
        listOf(
            "zone Blue Lock (Muneyuki Kaneshiro) Digital-1499px NEO RIP-Club T01.cbz" to "Blue Lock",
            "Alice on Border Road (Asô-Kuroda) Digital- (PapriKa+ T03.cbz" to "Alice on Border Road",
            "World War Demons (Okabe) Digital T02.cbz" to "World War Demons",
            "Nine Lives Man (Chang-Sheng) (Paquet) Digital-1679px NEO RIP-Club T01.cbz" to "Nine Lives Man",
        ).forEach { (name, expected) ->
            assertEquals(expected, TelegramTitleParser.parse(name, null, doc).title, name)
        }
        assertEquals("Digital Devil Story", TelegramTitleParser.parse("Digital Devil Story T01.cbz", null, doc).title)
    }

    @Test
    fun `an announcement gives the work title without season and language`() {
        val parsed = TelegramTitleParser.parse(null, "Jigokuraku : Hell's Paradise season 01 VF", doc)
        assertEquals("Jigokuraku : Hell's Paradise", parsed.title)
        assertEquals(1, parsed.season)
    }

    @Test
    fun `author and edition groups at the end are not part of the title`() {
        listOf(
            "[@mangatheque_zone]A Silent Voice T01 (Oima) (2015) [Digital.cbz" to "A Silent Voice",
            "One-Punch Man (One-Murata) T12.cbz" to "One-Punch Man",
            "Jujutsu Kaisen (Akutami T03.cbz" to "Jujutsu Kaisen",
            "Gintama (Hideaki SORACHI) T40.cbz" to "Gintama",
            "Black Clover (Yûki TABATA) T02.cbz" to "Black Clover",
        ).forEach { (name, expected) ->
            assertEquals(expected, TelegramTitleParser.parse(name, null, doc).title, name)
        }
    }

    @Test
    fun `many open parentheses never make the parser hang`() {
        val samples = listOf(
            "Annonce (VF (scan (team (2024 (" + "(a ".repeat(40) + "fin du message sans parenthèse fermante",
            "Titre " + "(a ".repeat(30) + ") fin du message",
            "Titre " + " (".repeat(30) + ")x",
        )
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(2)) {
            samples.forEach {
                TelegramTitleParser.parse(null, it, doc)
                TelegramTitleParser.parse("$it.cbz", null, doc)
            }
        }
    }

    @Test
    fun `a random hex suffix is not part of the title`() {
        assertEquals("Chapter", TelegramTitleParser.parse("Chapter 52ed7b.cbz", null, doc).title)
        assertEquals("Début", TelegramTitleParser.parse("Début b239fb.cbz", null, doc).title)
        assertEquals("Blue Lock Episode Nagi", TelegramTitleParser.parse("Blue Lock Episode Nagi T01.cbz", null, doc).title)
        assertEquals("Ao Ashi", TelegramTitleParser.parse("Ao Ashi T12.cbz", null, doc).title)
        assertTrue(TelegramFileHeuristics.isJunkTitle(TelegramTitleParser.parse("Chapter 52ed7b.cbz", null, doc).title))
    }

    @Test
    fun `a dot between two words is a space`() {
        assertEquals("Gloutons Dragons", TelegramTitleParser.parse("Gloutons.Dragons T05.cbz", null, doc).title)
        assertEquals("Dr.Stone", TelegramTitleParser.parse("Dr.Stone T05.cbz", null, doc).title)
    }

    @Test
    fun `a chapter number glued to chap is read`() {
        val parsed = TelegramTitleParser.parse("God-Of-blackfield-Chap92.cbz", null, doc)
        assertEquals(92, parsed.chapterStart)
        assertEquals("God-Of-blackfield", parsed.title)
    }

    @Test
    fun `volumes are read as volumes, and an image width is never a number`() {
        val parsed = TelegramTitleParser.parse("zone Blue Lock (Muneyuki Kaneshiro) Digital-1499px NEO RIP-Club T01.cbz", null, doc)
        assertEquals("Blue Lock", parsed.title)
        assertEquals(null, parsed.chapterStart)
        assertEquals(1, parsed.volume)
        val other = TelegramTitleParser.parse("Nine Lives Man (Chang-Sheng) (Paquet) Digital-1679px NEO RIP-Club T02.cbz", null, doc)
        assertEquals(2, other.volume)
        assertEquals(3, TelegramTitleParser.parse("Slam Dunk Tome 3.cbz", null, doc).volume)
        assertEquals(12, TelegramTitleParser.parse("Berserk Vol. 12.cbz", null, doc).volume)
        // Un chapitre reste un chapitre, sans tome.
        val chapter = TelegramTitleParser.parse("One Piece Chapitre 1085.cbz", null, doc)
        assertEquals(1085, chapter.chapterStart)
        assertEquals(null, chapter.volume)
    }

    @Test
    fun `dotted release names keep only the work title`() {
        listOf(
            "Grand.Blue.Tome.01.FR-NoFace696.cbz" to "Grand Blue",
            "zone Chainsaw.Man.Tome.03.FR-NoFace696.cbz" to "Chainsaw Man",
            "Kaiju.Defense.Force.01.CBZ.eBook-NEO.RIP-Club.cbz" to "Kaiju Defense Force",
            "Grand.Blue.03.CBZ.eBook-Paprika+.cbz" to "Grand Blue",
            "Origin (Boichi) Digital- (PapriKa+ T10.cbz" to "Origin",
        ).forEach { (name, expected) ->
            assertEquals(expected, TelegramTitleParser.parse(name, null, doc).title, name)
        }
    }

    @Test
    fun `a channel handle in corner brackets is not part of the title`() {
        val parsed = TelegramTitleParser.parse(
            "_「@Mangatheque_zone」Nina_du_Royaume_aux_Étoiles_Tome_16.cbz",
            "「@Mangatheque_zone」Nina du Royaume aux Étoiles - Tome 16.cbz",
            doc,
        )
        assertEquals("Nina du Royaume aux Étoiles", parsed.title)
    }

    @Test
    fun `section headings and metadata labels are junk titles`() {
        listOf("SYNOPSIS", "Synopsis", "Résumé", "Titre original", "Genres", "Statut", "Auteur", "Description")
            .forEach { assertTrue(TelegramFileHeuristics.isJunkTitle(it), it) }
        assertFalse(TelegramFileHeuristics.isJunkTitle("Genre Chaser"))
    }

    @Test
    fun `an announcement title line reads the alternative title and skips the original one`() {
        assertEquals(
            "So What's Wrong with Getting Reborn as a Goblin? / Tengobu",
            TelegramTitleParser.announcementLine("Titre alternatif : So What's Wrong with Getting Reborn as a Goblin? / Tengobu  Titre original : Tensei Goblin / 転生"),
        )
        assertEquals(null, TelegramTitleParser.announcementLine("Titre original : 同居している剣聖の女師匠が可愛すぎて毎日幸せです"))
        assertEquals(null, TelegramTitleParser.announcementLine("SYNOPSIS\nIl était une fois"))
        assertEquals("Jigokuraku : Hell's Paradise season 01 VF", TelegramTitleParser.announcementLine("Jigokuraku : Hell's Paradise season 01 VF\nrésumé"))
    }

    @Test
    fun `advertising sentences are junk`() {
        listOf(
            "Comment rechercher un film ou une série Dans le groupe, écris directement le titre",
            "Return of the Devourer .Cbz vite : Gagnez avec chaque parrainage réussi ! Découvrez",
        ).forEach { assertTrue(TelegramFileHeuristics.isJunkTitle(it), it) }
        assertFalse(TelegramFileHeuristics.isJunkTitle("Zone of the Enders"))
    }

    @Test
    fun `leftovers of file names are junk`() {
        listOf("ed", "ed2", "ed3", "a", "dfc", "ecebbc", "T10", "IMG", "Chapitre 86", "Saison", "op1", "").forEach {
            assertTrue(TelegramFileHeuristics.isJunkTitle(it), it)
        }
    }

    @Test
    fun `long light novel titles are real titles`() {
        listOf(
            "Hello, I am a Witch and my Crush Wants me to Make a Love Potion!",
            "Even Though I'm a Super Timid Noble Girl, I Accepted the Bet From My Cunning Fiancé",
            "Magic Repo Man: Dumped by My Party, I'll Cash In With a Cute Support Fairy To Become a Hero",
        ).forEach { assertFalse(TelegramFileHeuristics.isJunkTitle(it), it) }
        val parsed = TelegramTitleParser.parse(
            "HelloIAmAWitchAndMyCrushWantsMeToMakeALovePotion_S01E09_VOSTFR_720p.mkv",
            "Hello, I am a Witch and my Crush Wants me to Make a Love Potion! S01E09 VOSTFR 720p",
            video,
        )
        assertEquals("Hello, I am a Witch and my Crush Wants me to Make a Love Potion!", parsed.title)
        assertFalse(TelegramFileHeuristics.isJunkTitle(parsed.title))
    }

    @Test
    fun `real titles are not junk`() {
        listOf("re0", "7seeds", "1984", "Cafe", "Dead", "Mob Psycho 100", "Gachiakuta", "Vincenzo", "Ao Ashi", "Edens Zero")
            .forEach { assertFalse(TelegramFileHeuristics.isJunkTitle(it), it) }
    }
}

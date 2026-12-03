package eu.kanade.tachiyomi.data.telegram.timeline

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Les règles de rangement décidées le 03/12/2026, sur des suites de messages qui imitent les canaux. */
class TelegramSegmenterTest {

    private var nextId = 1L

    private fun image(caption: String = "", album: Long = 0L) =
        TimelineMessage(id = nextId++, date = nextId * 60, image = true, caption = caption, albumId = album)

    private fun file(name: String) = TimelineMessage(id = nextId++, date = nextId * 60, image = false, fileName = name)

    private fun run(vararg messages: TimelineMessage) = TelegramSegmenter().apply { accept(messages.toList()) }

    private fun TelegramSegmenter.work(title: String) = works.single { it.title == title }

    @Test
    fun `files named only by number take the work of the announcement`() {
        val s = run(
            image("Absolute Sword Sense\nAprès avoir été abandonné par sa famille…"),
            file("Chapitre 1 VF.cbz"),
            file("Chapitre 2 VF.cbz"),
            file("Chapitre 3 VF.cbz"),
        )
        assertEquals(listOf("Absolute Sword Sense"), s.works.map { it.title })
        assertEquals(3, s.work("Absolute Sword Sense").units.size)
    }

    @Test
    fun `chapter titled files stay in the announced work`() {
        val s = run(
            image("Jujutsu Kaisen\nChapitre précédent 👇\nhttps://t.me/scan05/40"),
            file("230 _ La bataille du No man's land de Shinjuku ⑧.cbz"),
            file("231 _ La bataille du No man's land de Shinjuku ⑨.cbz"),
        )
        assertEquals(listOf("Jujutsu Kaisen"), s.works.map { it.title })
        assertEquals(2, s.work("Jujutsu Kaisen").units.size)
    }

    @Test
    fun `a new announcement of the same work continues it`() {
        val s = run(
            image("Absolute Sword Sense"),
            file("Chapitre 1 VF.cbz"),
            image("Myst Might Mayhem"),
            file("Chapitre 1.cbz"),
            image("Absolute Sword Sense"),
            file("Chapitre 2 VF.cbz"),
        )
        assertEquals(2, s.works.size)
        assertEquals(2, s.work("Absolute Sword Sense").units.size)
        assertEquals(2, s.work("Absolute Sword Sense").segments.size)
    }

    @Test
    fun `an image followed by no file creates nothing`() {
        val s = run(
            image("Berserk ベルセルク"),
            file("Berserk T01.pdf"),
            image("Lisez BERSERK pourquoi ? Parce que vous allez rire"),
            image("C'est grave, HxH va finir comme Berserk..."),
            image("Berserk T36"),
            file("Berserk T36.cbz"),
        )
        assertEquals(listOf("Berserk"), s.works.map { it.title })
        assertEquals(setOf("t1", "t36"), s.work("Berserk").units.map { it.key }.toSet())
    }

    @Test
    fun `an ad between two files of a series is ignored`() {
        val s = run(
            image("Berserk 1-42"),
            file("Berserk - 01@BD_fr.cbz"),
            file("Berserk - 02@BD_fr.cbz"),
            image("Rejoignez notre canal @mangas"),
            file("Berserk - 03@BD_fr.cbz"),
        )
        assertEquals(1, s.works.size)
        assertEquals(3, s.works.single().units.size)
    }

    @Test
    fun `an unknown ad caption does not steal files that clearly continue the work`() {
        val s = run(
            image("[🇯🇵] 20th Century Boys"),
            file("[@ManGas_Worlds] 20th Century Boys T01.cbr"),
            image("Nouveau canal : Mangas VF HD"),
            file("[@ManGas_Worlds] 20th Century Boys T02.cbr"),
        )
        assertEquals(listOf("20th Century Boys"), s.works.map { it.title })
        assertEquals(2, s.works.single().units.size)
        assertEquals(1, s.warnings.size)
    }

    @Test
    fun `a captionless image opens a silent announcement when files carry another title`() {
        val s = run(
            image("Return of the Mount Hua Sect"),
            file("Chapitre 153.cbz"),
            image(),
            file("Alice in Murderland - Tome 01@BD_fr.cbr"),
            image(),
            file("Alice in Murderland - Tome 02@BD_fr.cbr"),
        )
        assertEquals(2, s.works.size)
        val alice = s.works.single { it.title.startsWith("Alice in Murderland") }
        assertEquals(2, alice.units.size)
        assertEquals(SegmentSource.SILENT, alice.segments.first().source)
    }

    @Test
    fun `a captionless cover image keeps the current work`() {
        val s = run(
            image("{@Scan05} [🇯🇵] Gate - Au-delà de la porte /Gate - Jietai Kanochi nite, Kaku Tatakaeri"),
            image(),
            file("Gate - Au-delà de la porte - 01 - Tome 1@BD_fr.cbr"),
            image(),
            file("Gate - Au-delà de la porte - 02 - Tome 2@BD_fr.cbr"),
        )
        assertEquals(1, s.works.size)
        assertEquals(2, s.works.single().units.size)
    }

    @Test
    fun `a chatter caption followed by files of another work acts as a silent announcement`() {
        val s = run(
            image("Return of the Mount Hua Sect"),
            file("Chapitre 1.cbz"),
            image("😂😂"),
            file("Rebirth_ City Deity chap 01-40.cbz"),
        )
        assertEquals(2, s.works.size)
    }

    @Test
    fun `duplicate tomes are kept once`() {
        val s = run(
            image("Berserk 1-42"),
            file("Berserk - 01@BD_fr.cbz"),
            image("[🇯🇵] Berserk ベルセルク"),
            file("Berserk T01.pdf"),
            file("Berserk T02.pdf"),
        )
        val berserk = s.works.single()
        assertEquals(2, berserk.units.size)
        assertEquals(1, berserk.duplicates)
    }

    @Test
    fun `album images form one announcement whatever image holds the caption`() {
        val s = run(
            image(album = 7),
            image("Akira", album = 7),
            file("[@MangaStom] Akira T01.cbz"),
        )
        assertEquals(listOf("Akira"), s.works.map { it.title })
    }

    private val swordSense = arrayOf(
        image("Absolute Sword Sense"),
        file("Chapitre 1 VF.cbz"),
        image("🖋 ➣ TITRE: Le Sens de l'épée\n📝 ➣AUTEUR : Han Joong Wol Ya"),
        file("[@scan05] Absolute Sword Sense 71-75.cbz"),
        image("🖋 ➣ TITRE: Le Sens de l'épée\n📝 ➣AUTEUR : Han Joong Wol Ya"),
        file("Chapitre 76.cbz"),
    )

    @Test
    fun `an announcement under another title joins the work its files name once confirmed`() {
        val asked = mutableListOf<Pair<String, String>>()
        val s = TelegramSegmenter(judge = { a, b -> asked += a to b; true }).apply { accept(swordSense.toList()) }
        val work = s.works.single()
        assertEquals("Absolute Sword Sense", work.title)
        assertEquals(1 + 5 + 1, work.chapterCount)
        assertEquals(listOf("Le Sens de l'épée" to "Absolute Sword Sense"), asked)
    }

    @Test
    fun `without confirmation the files stay right but the title is not attached`() {
        val s = TelegramSegmenter().apply { accept(swordSense.toList()) }
        val sword = s.works.single { it.title == "Absolute Sword Sense" }
        assertEquals(1 + 5, sword.chapterCount)
        assertEquals(1, s.aliasCandidates.size)
        // La deuxième annonce « Le Sens de l'épée », sans nom dans les fichiers, reste une œuvre à part
        // tant que l'IA n'a pas confirmé.
        assertEquals(2, s.works.size)
    }

    @Test
    fun `a misposted file does not make a real announcement an alias`() {
        val s = run(
            image("🖋 ➣ TITRE: I Became The Villain's Mother"),
            file("I_Became_the_Mother_of_the_Villain (1).zip"),
            image("🖋 ➣ TITRE: I became the Male Lead’s Adopted Daughter"),
            file("I_Became_the_Mother_of_the_Villain (1).zip"),
            image("🖋 ➣ TITRE: I became the Male Lead’s Adopted Daughter"),
            file("Chapitre 1.cbz"),
        )
        val villain = s.works.single { it.title == "I Became The Villain's Mother" }
        assertEquals(setOf("I Became The Villain's Mother"), villain.titles.keys)
        assertEquals(2, s.works.size)
    }

    @Test
    fun `bare numbers in a work published in tomes are tomes`() {
        val s = run(
            image("Berserk 1-42"),
            file("Berserk - 01@BD_fr.cbz"),
            file("Berserk - 02@BD_fr.cbz"),
            image("[🇯🇵] Berserk ベルセルク"),
            file("Berserk T01.pdf"),
            file("Berserk T02.pdf"),
            file("Berserk T03.pdf"),
        )
        val berserk = s.works.single()
        assertEquals(listOf("t1", "t2", "t3"), berserk.units.map { it.key })
        assertEquals(2, berserk.duplicates)
    }

    @Test
    fun `overlapping chapter packs only keep files that add chapters`() {
        val s = run(
            image("[@Scan05] Absolute Dominion"),
            file("Absolute Dominion 01-05.cbz"),
            file("Absolute Dominion 06-10.cbz"),
            image("Absolute Dominion"),
            file("Absolute Dominion 01-05.cbz"),
            file("Absolute Dominion 08-12.cbz"),
        )
        val work = s.works.single()
        assertEquals(12, work.chapterCount)
        assertEquals(1, work.duplicates)
    }

    private fun video(name: String) =
        TimelineMessage(id = nextId++, date = nextId * 60, image = false, fileName = name, video = true)

    @Test
    fun `episodes are counted per season and never become tomes`() {
        val s = run(
            image("Jigokuraku : Hell's Paradise saison 01 VF"),
            video("Jigokuraku S01E01 VF.mkv"),
            video("Jigokuraku S01E02 VF.mkv"),
            image("Jigokuraku : Hell's Paradise saison 02 VF"),
            video("Jigokuraku S02E01 VF.mkv"),
            video("Jigokuraku S01E02 VF.mkv"),
        )
        val work = s.works.single()
        assertEquals(listOf("s1e1-1", "s1e2-2", "s2e1-1"), work.units.map { it.key })
        assertEquals(1, work.duplicates)
    }

    @Test
    fun `files before any announcement are unsorted`() {
        val s = run(file("Chapitre 4.cbz"))
        assertEquals(0, s.works.size)
        assertEquals(SegmentSource.UNSORTED, s.segments.single().source)
        assertNull(s.segments.single().work)
    }

    @Test
    fun `caption title cleaning`() {
        val r = RuleAnnouncementReader
        assertEquals("Regression of the Close Combat Mage", r.read("🖋 ➣ TITRE: Regression of the Close Combat Mage\n📝 ➣AUTEUR : MUYOSHI").title)
        assertEquals("20th Century Boys", r.read("[🇯🇵] 20th Century Boys").title)
        assertEquals("Monsters", r.read("[@Scan05] Monsters").title)
        assertEquals("Absolute Dominion", r.read("[@Scan05] Absolute Dominion").title)
        assertEquals("The Tutorial is too Hard", r.read("The Tutorial is too Hard\n⚜@scan05⚜").title)
        assertEquals("Blade of Retribution", r.read("Nom: ➤ Blade of Retribution / Lame de Rétribution ➤ Genre : Action").title)
        assertEquals(
            "The Berserker Rises to Greatness",
            r.read("[🇯🇵] Titre alternatif : The Berserker Rises to Greatness. / Black Summoner / Kuro no Shoukan Samurai\nTitre original : 黒の召喚士").title,
        )
        assertEquals("Hell 58", r.read("Hell 58").title)
        assertEquals(false, r.read("😂😂").isAnnouncement)
        assertEquals(false, r.read("Svp es-ce que l'un des vous connaissez les nom de ses webtoons ?").isAnnouncement)
    }
}

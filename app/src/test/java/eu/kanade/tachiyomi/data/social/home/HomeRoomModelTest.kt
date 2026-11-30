package eu.kanade.tachiyomi.data.social.home

import eu.kanade.tachiyomi.data.social.WorkSourceRef
import eu.kanade.tachiyomi.data.social.identity.WorkId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeRoomModelTest {

    private val me = "@kev:matrix.org"
    private val work = WorkId.parse("anilist:16498")!!

    // ---- topics

    @Test
    fun `home and library topics give back their owner`() {
        assertEquals(me, HomeTopics.homeOwner(HomeTopics.home(me)))
        assertEquals(me, HomeTopics.libraryOwner(HomeTopics.library(me)))
    }

    @Test
    fun `a topic of another room is not a home room`() {
        assertNull(HomeTopics.homeOwner(HomeTopics.library(me)))
        assertTrue(HomeTopics.isLegacyLibrary("shiro:library:$me"))
        assertNull(HomeTopics.libraryOwner("shiro:library:$me"))
        assertFalse(HomeTopics.isLegacyLibrary(HomeTopics.library(me)))
        assertNull(HomeTopics.homeOwner("shiro:story:$me"))
        assertNull(HomeTopics.homeOwner("shiro:home:not-a-user"))
        assertNull(HomeTopics.homeOwner(null))
    }

    @Test
    fun `the rooms of the first model are recognised so they can be left`() {
        assertTrue(HomeTopics.isLegacyWorkRoom("Shiro · anilist:16498 · fil de $me"))
        assertFalse(HomeTopics.isLegacyWorkRoom(HomeTopics.home(me)))
        assertFalse(HomeTopics.isLegacyWorkRoom("shiro:activity:$me"))
        assertFalse(HomeTopics.isLegacyWorkRoom(null))
    }

    // ---- thread root

    @Test
    fun `a thread root names its work`() {
        val body = WorkThreadRoot.body("Shingeki no Kyojin", work)
        assertEquals("Fil · Shingeki no Kyojin · anilist:16498", body)
        assertEquals(work, WorkThreadRoot.workIdOf(body))
        assertEquals("Shingeki no Kyojin", WorkThreadRoot.titleOf(body))
    }

    @Test
    fun `a title with the separator still reads back`() {
        val body = WorkThreadRoot.body("Re · Zero", work)
        assertEquals(work, WorkThreadRoot.workIdOf(body))
        assertEquals("Re - Zero", WorkThreadRoot.titleOf(body))
    }

    @Test
    fun `a message that is not a root is not read as one`() {
        assertNull(WorkThreadRoot.workIdOf("Salut tout le monde"))
        assertNull(WorkThreadRoot.workIdOf("Fil · seulement deux"))
        assertNull(WorkThreadRoot.workIdOf("Fil · titre · pas-un-id"))
    }

    @Test
    fun `the root content carries the marker and the work`() {
        val content = WorkThreadRoot.content("Frieren", WorkId.parse("anilist:154587")!!, "anime")
        assertTrue("\"org.shiro.thread\"" in content)
        assertTrue("\"workId\":\"anilist:154587\"" in content)
        assertTrue("\"episodeKey\":\"MAIN\"" in content)
    }

    // ---- episode tag

    @Test
    fun `an episode tag is written and read back`() {
        val extra = EpisodeTag.extraJson(12.0)
        assertEquals("""{"org.shiro.ep":12}""", extra)
        assertEquals(12.0, EpisodeTag.parse("""{"msgtype":"m.text","body":"x","org.shiro.ep":12}"""))
        assertEquals(12.5, EpisodeTag.parse(EpisodeTag.extraJson(12.5)))
    }

    @Test
    fun `no tag, a zero tag or garbage reads as none`() {
        assertNull(EpisodeTag.parse("""{"msgtype":"m.text","body":"x"}"""))
        assertNull(EpisodeTag.parse("""{"org.shiro.ep":0}"""))
        assertNull(EpisodeTag.parse(null))
        assertNull(EpisodeTag.parse(""))
    }

    @Test
    fun `the label says episode or chapter`() {
        assertEquals("Ép. 7", EpisodeTag.label(7.0, isManga = false))
        assertEquals("Ch. 312", EpisodeTag.label(312.0, isManga = true))
        assertEquals("Ch. 12.5", EpisodeTag.label(12.5, isManga = true))
    }

    // ---- spoilers

    @Test
    fun `a message about an unseen episode is hidden`() {
        assertTrue(SpoilerRules.isHidden(messageEpisode = 8.0, seenUpTo = 5.0))
        assertTrue(SpoilerRules.isHidden(messageEpisode = 1.0, seenUpTo = null))
    }

    @Test
    fun `a message about a seen episode, or about none, is shown`() {
        assertFalse(SpoilerRules.isHidden(messageEpisode = 5.0, seenUpTo = 5.0))
        assertFalse(SpoilerRules.isHidden(messageEpisode = 3.0, seenUpTo = 5.0))
        assertFalse(SpoilerRules.isHidden(messageEpisode = null, seenUpTo = null))
    }

    // ---- library entry

    private fun entry(cover: String? = "https://img.example/c.jpg") = LibraryEntry(
        kind = "anime",
        workId = "anilist:16498",
        ids = mapOf("anilist" to "16498"),
        title = "Shingeki no Kyojin",
        coverUrl = cover,
        source = WorkSourceRef("anime", 42L, "Anime-Sama", "eu.kanade.tachiyomi.animeextension.fr.animesama", "/catalogue/snk/"),
        catalogId = "anilist:16498",
        addedAt = 1_800_000_000_000L,
    )

    @Test
    fun `a library entry survives its message`() {
        val message = LibraryEntryCodec.content(entry())
        val root = kotlinx.serialization.json.Json.parseToJsonElement(message) as kotlinx.serialization.json.JsonObject
        val msgtype = (root["msgtype"] as kotlinx.serialization.json.JsonPrimitive).content
        val body = (root["body"] as kotlinx.serialization.json.JsonPrimitive).content
        assertEquals(entry(), LibraryEntryCodec.decode(msgtype, body))
    }

    @Test
    fun `an entry with a blank title, a bad id or another type is refused`() {
        val good = LibraryEntryCodec.content(entry())
        val body = (kotlinx.serialization.json.Json.parseToJsonElement(good) as kotlinx.serialization.json.JsonObject)["body"]
            .let { (it as kotlinx.serialization.json.JsonPrimitive).content }
        assertNull(LibraryEntryCodec.decode("m.text", body))
        assertNull(LibraryEntryCodec.decode(LibraryEntryCodec.MSGTYPE, body.replace("Shingeki no Kyojin", " ")))
        assertNull(LibraryEntryCodec.decode(LibraryEntryCodec.MSGTYPE, body.replace("anilist:16498\",\"ids", "pas-un-id\",\"ids")))
        assertNull(LibraryEntryCodec.decode(LibraryEntryCodec.MSGTYPE, "pas du json"))
    }

    @Test
    fun `only a web cover is kept`() {
        val body = (kotlinx.serialization.json.Json.parseToJsonElement(LibraryEntryCodec.content(entry("file:///sdcard/c.jpg"))) as kotlinx.serialization.json.JsonObject)["body"]
            .let { (it as kotlinx.serialization.json.JsonPrimitive).content }
        assertNotNull(LibraryEntryCodec.decode(LibraryEntryCodec.MSGTYPE, body))
        assertNull(LibraryEntryCodec.decode(LibraryEntryCodec.MSGTYPE, body)!!.coverUrl)
    }
}

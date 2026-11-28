package eu.kanade.tachiyomi.data.social.home

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExtraContentTest {

    private fun obj(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    @Test
    fun `fields of several parts end up in one object`() {
        val merged = ExtraContent.merge(EpisodeTag.extraJson(7.0), """{"other":"x"}""", null)!!
        val o = obj(merged)
        assertEquals("7", o["org.shiro.ep"]!!.jsonPrimitive.content)
        assertEquals("x", o["other"]!!.jsonPrimitive.content)
    }

    @Test
    fun `nothing to merge gives nothing`() {
        assertNull(ExtraContent.merge(null, null))
        assertNull(ExtraContent.merge("pas du json"))
    }

    @Test
    fun `fields are added to a content without losing it`() {
        val content = """{"msgtype":"m.text","body":"salut"}"""
        val withTag = ExtraContent.addTo(content, EpisodeTag.extraJson(3.0))
        val o = obj(withTag)
        assertEquals("salut", o["body"]!!.jsonPrimitive.content)
        assertEquals(3.0, EpisodeTag.parse(withTag))
    }

    @Test
    fun `no extra leaves the content as it is`() {
        val content = """{"msgtype":"m.text","body":"salut"}"""
        assertEquals(content, ExtraContent.addTo(content, null))
        assertEquals(content, ExtraContent.addTo(content, "pas du json"))
    }

    @Test
    fun `a thread message carries the thread relation, the episode and the mentions`() {
        val mention = WorkMention("anilist:154587", "Frieren")
        val content = ExtraContent.addTo(
            """{"msgtype":"m.text","body":"vu #Frieren"}""",
            ExtraContent.merge(EpisodeTag.extraJson(12.0), WorkMentions.extraJson(listOf(mention))),
        )
        val threaded = ThreadRelation.attach(content, "\$root:matrix.org")
        val relation = obj(threaded)["m.relates_to"]!!.jsonObject
        assertEquals("m.thread", relation["rel_type"]!!.jsonPrimitive.content)
        assertEquals("\$root:matrix.org", relation["event_id"]!!.jsonPrimitive.content)
        assertEquals("true", relation["is_falling_back"]!!.jsonPrimitive.content)
        assertEquals("\$root:matrix.org", relation["m.in_reply_to"]!!.jsonObject["event_id"]!!.jsonPrimitive.content)
        assertEquals(12.0, EpisodeTag.parse(threaded))
        assertEquals(listOf(mention), WorkMentions.parse(threaded))
    }

    @Test
    fun `an answer to a message in the thread quotes that message`() {
        val threaded = ThreadRelation.attach("""{"msgtype":"m.text","body":"oui"}""", "\$root", inReplyToEventId = "\$msg")
        val relation = obj(threaded)["m.relates_to"]!!.jsonObject
        assertEquals("false", relation["is_falling_back"]!!.jsonPrimitive.content)
        assertEquals("\$msg", relation["m.in_reply_to"]!!.jsonObject["event_id"]!!.jsonPrimitive.content)
        assertTrue("\$root" in threaded)
    }
}

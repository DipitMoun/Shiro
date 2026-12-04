package eu.kanade.tachiyomi.data.social.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WorkMentionsTest {

    private val frieren = WorkMention("anilist:154587", "Frieren", coverUrl = "https://img.example/f.jpg")
    private val onePiece = WorkMention("anilist:21", "One Piece", kind = "manga")
    private val one = WorkMention("anilist:99", "One")

    @Test
    fun `mentions travel as a field and come back`() {
        val extra = WorkMentions.extraJson(listOf(frieren, onePiece))!!
        assertEquals(listOf(frieren, onePiece), WorkMentions.parse(extra))
    }

    @Test
    fun `no mention gives no field, and a bad field gives none`() {
        assertNull(WorkMentions.extraJson(emptyList()))
        assertEquals(emptyList<WorkMention>(), WorkMentions.parse("""{"org.shiro.mentions":"oops"}"""))
        assertEquals(emptyList<WorkMention>(), WorkMentions.parse("pas du json"))
        assertEquals(emptyList<WorkMention>(), WorkMentions.parse(null))
    }

    @Test
    fun `at most five different works are sent`() {
        val many = (1..9).map { WorkMention("anilist:$it", "Oeuvre $it") }
        assertEquals(5, WorkMentions.parse(WorkMentions.extraJson(many + many.first())).size)
    }

    @Test
    fun `the body is cut into text and works`() {
        val segments = WorkMentions.segments("Tu as vu #Frieren ? Et #One Piece aussi", listOf(frieren, onePiece))
        assertEquals(
            listOf(
                MentionSegment.Text("Tu as vu "),
                MentionSegment.Work(frieren),
                MentionSegment.Text(" ? Et "),
                MentionSegment.Work(onePiece),
                MentionSegment.Text(" aussi"),
            ),
            segments,
        )
    }

    @Test
    fun `the longest title wins`() {
        val segments = WorkMentions.segments("#One Piece", listOf(one, onePiece))
        assertEquals(listOf(MentionSegment.Work(onePiece)), segments)
    }

    @Test
    fun `a hash with no matching work stays text`() {
        assertEquals(listOf(MentionSegment.Text("#hashtag tout court")), WorkMentions.segments("#hashtag tout court", listOf(frieren)))
        assertEquals(listOf(MentionSegment.Text("rien")), WorkMentions.segments("rien", emptyList()))
    }

    @Test
    fun `the query is what follows a hash that starts a word`() {
        assertEquals(MentionQuery(start = 6, text = "Fri"), WorkMentions.activeQuery("Salut #Fri", 10))
        assertEquals(MentionQuery(start = 0, text = ""), WorkMentions.activeQuery("#", 1))
    }

    @Test
    fun `no query inside a word, after a line break or when too long`() {
        assertNull(WorkMentions.activeQuery("a#b", 3))
        assertNull(WorkMentions.activeQuery("#Fri\nsuite", 10))
        assertNull(WorkMentions.activeQuery("#" + "x".repeat(60), 61))
        assertNull(WorkMentions.activeQuery("pas de dièse", 5))
    }

    @Test
    fun `choosing a work replaces the query and moves the cursor`() {
        val text = "Salut #Fri"
        val query = WorkMentions.activeQuery(text, text.length)!!
        val (next, cursor) = WorkMentions.apply(text, text.length, query, frieren)
        assertEquals("Salut #Frieren ", next)
        assertEquals(next.length, cursor)
    }

    @Test
    fun `a mention that was erased is not sent`() {
        assertEquals(listOf(frieren), WorkMentions.stillPresent("Voir #Frieren", listOf(frieren, onePiece)))
        assertTrue(WorkMentions.stillPresent("rien", listOf(frieren)).isEmpty())
    }
}

package eu.kanade.tachiyomi.data.telegram.index

import android.util.Log
import eu.kanade.tachiyomi.data.telegram.TelegramPreferences
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramChannelInfo
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramChannelScraper
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramFileKind
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramFileMetadata
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramMessageFilter
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramTimelineItem
import eu.kanade.tachiyomi.data.telegram.timeline.TimelinePage
import eu.kanade.tachiyomi.data.telegram.timeline.TimelinePageSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Toute la chaîne de la lecture chronologique (lecteur par fenêtres, rangement, construction de
 * l'index, reprise) sur un canal exporté par la sonde. Ne tourne que si `SHIRO_TIMELINE` pointe
 * vers un export ; `SHIRO_TIMELINE_REPORT` reçoit le rapport (avec le suffixe -index).
 */
class TelegramTimelineIndexerRealDataTest {

    private val chatId = -1001851899289L

    private class Raw(val id: Long, val date: Long, val topic: Long, val album: Long, val kind: String, val caption: String, val name: String, val size: Long)

    private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.content.orEmpty()
    private fun JsonObject.long(key: String) = this[key]?.jsonPrimitive?.longOrNull ?: 0L

    @Test
    fun `reads, ranges and resumes the exported channel`() {
        val path = System.getenv("SHIRO_TIMELINE")
        assumeTrue(path != null && File(path).exists(), "SHIRO_TIMELINE absent")
        mockkStatic(Log::class)
        every { Log.println(any(), any(), any()) } returns 0
        every { Log.getStackTraceString(any()) } returns ""

        val raws = File(path!!).readLines().filter { it.isNotBlank() }.map { line ->
            val o = Json.parseToJsonElement(line).jsonObject
            Raw(o.long("id"), o.long("d"), o.long("t"), o.str("a").toLongOrNull() ?: 0L, o.str("k"), o.str("c"), o.str("n"), o.long("s"))
        }.sortedBy { it.id }
        val byFilter = mapOf(
            "PHOTO" to raws.filter { it.kind == "photo" },
            "DOCUMENT" to raws.filter { it.kind == "doc" },
            "VIDEO" to raws.filter { it.kind == "video" },
        )
        var calls = 0
        val source = object : TimelinePageSource<TelegramTimelineItem> {
            override suspend fun page(filter: String, fromId: Long): TimelinePage<TelegramTimelineItem> {
                calls++
                val all = byFilter.getValue(filter)
                val newer = all.filter { it.id > fromId }.take(99)
                return TimelinePage((listOfNotNull(all.lastOrNull { it.id <= fromId }) + newer).map { it.toItem() })
            }
            override fun idOf(message: TelegramTimelineItem) = message.id
        }

        var stored: TelegramChannelIndex? = null
        var writes = 0
        val store = mockk<TelegramIndexStore>()
        every { store.writeChannel(any(), any()) } answers { stored = firstArg(); writes++ }
        every { store.channel(chatId) } answers { stored }
        val preferences = mockk<TelegramPreferences>(relaxed = true)
        every { preferences.forcedWork(any()) } returns null
        val resolver = mockk<TelegramWorkResolver>()
        every { resolver.peek(any(), any(), any(), any()) } returns null
        every { resolver.revoked(any(), any(), any(), any()) } returns false
        var last = raws.last().id to raws.last().date
        val scraper = mockk<TelegramChannelScraper>()
        coEvery { scraper.lastMessage(chatId) } answers { last }
        coEvery { scraper.firstMessage(chatId) } returns (raws.first().id to raws.first().date)
        every { scraper.timelineSource(chatId) } returns source

        val classify: (TelegramFileMetadata, TelegramMediaKind?, String?) -> TelegramIndexedFile? = { m, _, _ ->
            TelegramIndexedFile(
                fileId = m.fileId, messageId = m.messageId, chatId = m.chatId, fileName = m.fileName,
                sizeBytes = m.sizeBytes, date = m.date, threadId = m.messageThreadId,
                mediaKind = if (m.kind == TelegramFileKind.VIDEO) TelegramMediaKind.VIDEO else TelegramMediaKind.DOCUMENT,
                title = "", workId = "", albumId = m.albumId,
            )
        }
        val info = TelegramChannelInfo(chatId, "Canal de test")
        val filters = listOf(TelegramMessageFilter.VIDEO, TelegramMessageFilter.DOCUMENT, TelegramMessageFilter.PHOTO)

        // 1. Lecture en une fois.
        val one = TelegramTimelineIndexer(scraper, store, preferences, resolver, classify)
        val t0 = System.nanoTime()
        val full = runBlocking { one.sync(chatId, info, null, filters, null, Long.MAX_VALUE) {} }
        val fullMs = (System.nanoTime() - t0) / 1_000_000
        val fullWrites = writes
        val json = Json { encodeDefaults = true }
        val t1 = System.nanoTime()
        val encoded = json.encodeToString(full.index)
        val encodeMs = (System.nanoTime() - t1) / 1_000_000

        // 2. Lecture en deux fois (le canal s'arrête à mi-chemin, puis de nouveaux messages arrivent),
        //    avec un indexeur neuf pour la seconde moitié : l'état est rejoué depuis l'index enregistré.
        stored = null
        val mid = raws[raws.size / 2]
        last = mid.id to mid.date
        runBlocking { TelegramTimelineIndexer(scraper, store, preferences, resolver, classify).sync(chatId, info, null, filters, null, Long.MAX_VALUE) {} }
        last = raws.last().id to raws.last().date
        val resumed = runBlocking { TelegramTimelineIndexer(scraper, store, preferences, resolver, classify).sync(chatId, info, stored, filters, null, Long.MAX_VALUE) {} }

        fun shape(index: TelegramChannelIndex) = index.files.groupBy { it.workId }.mapValues { (_, f) -> f.map { it.messageId to it.duplicate }.toSet() }
        assertEquals(full.index.files.size, resumed.index.files.size)
        assertEquals(shape(full.index), shape(resumed.index), "la reprise doit ranger exactement comme la lecture d'une traite")
        assertTrue(full.index.historyComplete)

        val index = full.index
        val report = buildString {
            appendLine("lecture d'une traite : ${fullMs} ms, $calls appels de page, $fullWrites écritures d'index")
            appendLine("index JSON : ${encoded.length / 1024} Ko encodé en $encodeMs ms")
            appendLine("fichiers=${index.files.size} doublons=${index.files.count { it.duplicate }} œuvres=${index.works.size} images=${index.contexts.size}")
            appendLine("à trier=${index.works.filter { it.title == UNSORTED_TITLE }.sumOf { it.fileCount }}")
            appendLine("lu jusqu'au ${telegramReadUntilLabel(index.readUntilDate)} (premier message ${index.firstMessageDate}, dernier ${index.lastMessageDate})")
            appendLine()
            val byWork = index.files.groupBy { it.workId }
            for (q in listOf("20th Century", "Absolute Dominion", "Absolute Reign", "Alice in Murderland", "Absolute Sword Sense", "Berserk", "Ore no Genjitsu")) {
                index.works.filter { w -> (listOf(w.title) + w.aliases).any { it.contains(q, ignoreCase = true) } }.forEach { w ->
                    val files = byWork[w.id].orEmpty().filterNot { it.duplicate }.sortedBy { it.messageId }
                    appendLine("== ${w.title} [${w.id}] fichiers=${w.fileCount} unités=${w.episodeCount} annonces=${w.announcementDates.size} alias=${w.aliases}")
                    appendLine("   " + files.joinToString(" ") { f -> f.volume?.let { "t$it" } ?: f.chapterStart?.let { "c$it-${f.chapterEnd ?: it}" } ?: "?" })
                }
            }
        }
        System.getenv("SHIRO_TIMELINE_REPORT")?.let { File(it.replace(".txt", "-index.txt")).writeText(report) }
        println(report)
    }

    private fun Raw.toItem() = TelegramTimelineItem(
        id = id,
        date = date,
        threadId = topic,
        albumId = album,
        image = kind == "photo",
        caption = if (kind == "photo") caption else "",
        file = if (kind == "photo") null else TelegramFileMetadata(
            chatId = chatId, messageId = id, fileId = (id shr 20).toInt(), fileName = name, sizeBytes = size,
            mimeType = null, caption = caption.ifBlank { null }, durationSeconds = null, width = null, height = null,
            kind = if (kind == "video") TelegramFileKind.VIDEO else TelegramFileKind.DOCUMENT,
            date = date, messageThreadId = topic, albumId = album,
        ),
    )
}

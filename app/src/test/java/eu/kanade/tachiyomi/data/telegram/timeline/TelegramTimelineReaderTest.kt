package eu.kanade.tachiyomi.data.telegram.timeline

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Lecture par fenêtres et réglage automatique des lectures simultanées, contre un faux Telegram :
 * pages de 100 au plus, 200 ms par page, et « attends » au-delà d'un nombre de lectures en cours.
 */
class TelegramTimelineReaderTest {

    private val step = TelegramTimelineReader.MESSAGE_STEP

    private class FakeTelegram(
        val messages: Map<String, List<Long>>,
        val floodAbove: Int,
        val latencyMs: (concurrent: Int) -> Long = { 200L },
    ) : TimelinePageSource<Long> {
        val inFlight = AtomicInteger()
        val maxSeen = AtomicInteger()
        val floodsSent = AtomicInteger()

        override suspend fun page(filter: String, fromId: Long): TimelinePage<Long> {
            val now = inFlight.incrementAndGet()
            try {
                maxSeen.accumulateAndGet(now) { a, b -> maxOf(a, b) }
                if (now > floodAbove) {
                    floodsSent.incrementAndGet()
                    throw TimelineFloodWait(3)
                }
                delay(latencyMs(now))
                val all = messages.getValue(filter)
                // Comme Telegram : le message de départ (ou le précédent) et jusqu'à 99 plus récents.
                val newer = all.filter { it > fromId }.take(99)
                val older = all.lastOrNull { it <= fromId }
                return TimelinePage(listOfNotNull(older) + newer.reversed())
            } finally {
                inFlight.decrementAndGet()
            }
        }

        override fun idOf(message: Long) = message
    }

    private fun channel(count: Int, seed: Int): Map<String, List<Long>> {
        val random = Random(seed)
        val ids = (2L..(count * 3L)).shuffled(random).take(count).sorted().map { it * step }
        val photos = ids.filterIndexed { i, _ -> i % 7 == 0 }
        val docs = ids - photos.toSet()
        return mapOf("photo" to photos, "doc" to docs)
    }

    @Test
    fun `reads every message once in order, window after window`() = runTest {
        val data = channel(6000, 1)
        val fake = FakeTelegram(data, floodAbove = 100)
        val limiter = TelegramAdaptiveLimiter(start = 2)
        val reader = TelegramTimelineReader(fake, listOf("photo", "doc"), limiter, now = { testScheduler.currentTime })
        val seen = mutableListOf<Long>()
        var lastEnd = 0L
        reader.read(0L, data.values.flatten().max()) { end, window ->
            assertTrue(end > lastEnd)
            assertTrue(window.all { it > lastEnd && it <= end })
            lastEnd = end
            seen += window
        }
        assertEquals(data.values.flatten().sorted(), seen)
    }

    @Test
    fun `climbs while faster, steps down one notch at the first wait and holds`() = runTest {
        val data = channel(20000, 2)
        val fake = FakeTelegram(data, floodAbove = 6)
        val log = mutableListOf<String>()
        val limiter = TelegramAdaptiveLimiter(start = 2, log = { log += it })
        val reader = TelegramTimelineReader(fake, listOf("photo", "doc"), limiter, now = { testScheduler.currentTime })
        val seen = mutableListOf<Long>()
        reader.read(0L, data.values.flatten().max()) { _, window -> seen += window }

        assertEquals(data.values.flatten().sorted(), seen)
        assertTrue(fake.floodsSent.get() > 0, "le faux Telegram doit avoir demandé d'attendre")
        assertEquals(4, limiter.level, log.joinToString("\n"))
        assertTrue(limiter.settled)
        assertTrue(log.any { it.contains("2 → 4") }, log.joinToString("\n"))
        assertTrue(log.any { it.contains("4 → 8") }, log.joinToString("\n"))
        assertTrue(log.any { it.contains("attendre") && it.contains("8 → 4") }, log.joinToString("\n"))
    }

    @Test
    fun `sparse channels are crossed with wider slices`() = runTest {
        // 3000 messages répartis sur 2 millions d'identifiants (beaucoup de messages supprimés).
        val random = Random(4)
        val ids = (2L..2_000_000L).shuffled(random).take(3000).sorted().map { it * step }
        val data = mapOf("photo" to ids.filterIndexed { i, _ -> i % 5 == 0 }, "doc" to ids.filterIndexed { i, _ -> i % 5 != 0 })
        var calls = 0
        val fake = object : TimelinePageSource<Long> {
            val inner = FakeTelegram(data, floodAbove = 100)
            override suspend fun page(filter: String, fromId: Long): TimelinePage<Long> {
                calls++
                return inner.page(filter, fromId)
            }
            override fun idOf(message: Long) = message
        }
        val reader = TelegramTimelineReader(fake, listOf("photo", "doc"), TelegramAdaptiveLimiter(start = 4), now = { testScheduler.currentTime })
        val seen = mutableListOf<Long>()
        reader.read(0L, ids.max()) { _, window -> seen += window }
        assertEquals(ids, seen)
        // Sans élargissement : 2 000 000 / 512 tranches × 2 types ≈ 7 800 appels.
        assertTrue(calls < 1500, "appels=$calls")
    }

    @Test
    fun `stops climbing when more readers are not faster`() = runTest {
        val data = channel(20000, 3)
        // Débit plafonné par Telegram : au-delà de 4 lectures, chaque page prend proportionnellement plus.
        val fake = FakeTelegram(data, floodAbove = 100, latencyMs = { n -> if (n <= 4) 200L else 50L * n })
        val log = mutableListOf<String>()
        val limiter = TelegramAdaptiveLimiter(start = 1, log = { log += it })
        val reader = TelegramTimelineReader(fake, listOf("photo", "doc"), limiter, now = { testScheduler.currentTime })
        reader.read(0L, data.values.flatten().max()) { _, _ -> }

        assertEquals(0, fake.floodsSent.get())
        assertTrue(limiter.settled, log.joinToString("\n"))
        assertEquals(4, limiter.level, log.joinToString("\n"))
    }
}

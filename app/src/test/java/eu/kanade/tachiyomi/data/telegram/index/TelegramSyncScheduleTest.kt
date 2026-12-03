package eu.kanade.tachiyomi.data.telegram.index

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Calendar
import java.util.TimeZone

class TelegramSyncScheduleTest {

    private val zone = TimeZone.getTimeZone("Africa/Lagos")

    private fun at(day: Int, hour: Int, minute: Int): Long = Calendar.getInstance(zone).apply {
        clear()
        set(2026, Calendar.DECEMBER, day, hour, minute, 0)
    }.timeInMillis

    @Test
    fun `next run is today at noon in the morning`() {
        val now = at(3, 9, 30)
        assertEquals(at(3, 12, 0) - now, TelegramSyncJob.millisUntilNextDaily(now, zone))
    }

    @Test
    fun `next run is tomorrow at noon in the afternoon`() {
        val now = at(3, 13, 5)
        assertEquals(at(4, 12, 0) - now, TelegramSyncJob.millisUntilNextDaily(now, zone))
    }

    @Test
    fun `a run finishing right at noon schedules the next day`() {
        val now = at(3, 11, 55)
        assertEquals(at(4, 12, 0) - now, TelegramSyncJob.millisUntilNextDaily(now, zone))
    }
}

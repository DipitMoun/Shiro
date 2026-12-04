package shiro.platform

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class LogTest {

    private val previous = ShiroLog.sink
    private val previousSystem = ShiroLog.systemSink

    @AfterEach
    fun restore() {
        ShiroLog.sink = previous
        ShiroLog.systemSink = previousSystem
    }

    private data class Entry(val priority: LogPriority, val tag: String, val message: String, val throwable: Throwable?)

    @Test
    fun `logcat forwards priority, class name and message to the sink`() {
        val entries = mutableListOf<Entry>()
        ShiroLog.sink = LogSink { priority, tag, message, throwable -> entries += Entry(priority, tag, message, throwable) }
        val error = IllegalStateException("boom")

        logcat(LogPriority.WARN, error) { "hello" }

        entries shouldBe listOf(Entry(LogPriority.WARN, "LogTest", "hello", error))
    }

    @Test
    fun `log with an explicit tag keeps that tag`() {
        val entries = mutableListOf<Entry>()
        ShiroLog.systemSink = LogSink { priority, tag, message, throwable -> entries += Entry(priority, tag, message, throwable) }

        ShiroLog.log("SocialOverlay", LogPriority.ERROR) { "logout failed" }

        entries shouldBe listOf(Entry(LogPriority.ERROR, "SocialOverlay", "logout failed", null))
    }

    @Test
    fun `tagged logs go to the system sink and logcat to the debug sink`() {
        val debug = mutableListOf<String>()
        val system = mutableListOf<String>()
        ShiroLog.sink = LogSink { _, _, message, _ -> debug += message }
        ShiroLog.systemSink = LogSink { _, _, message, _ -> system += message }

        logcat { "verbose detail" }
        ShiroLog.log("SocialSync") { "sync state" }

        debug shouldBe listOf("verbose detail")
        system shouldBe listOf("sync state")
    }

    @Test
    fun `message lambda is not evaluated when the sink is the default`() {
        ShiroLog.sink = ShiroLog.Silent
        var evaluated = false
        logcat { evaluated = true; "x" }
        evaluated shouldBe false
    }
}

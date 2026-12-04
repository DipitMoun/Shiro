package shiro.desktop.platform

import shiro.platform.LogPriority
import shiro.platform.LogSink
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Logs of the desktop app: one file per day in the cache folder, warnings and errors also on
 * stderr. Debug lines are written only when SHIRO_DEBUG is set.
 */
class DesktopLogSink(private val dir: File, private val debug: Boolean) : LogSink {

    private val time = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val day = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    override fun log(priority: LogPriority, tag: String, message: String, throwable: Throwable?) {
        if (!debug && priority < LogPriority.INFO) return
        val now = LocalDateTime.now()
        val line = buildString {
            append(now.format(time)).append(' ').append(priority.name.first()).append('/').append(tag).append(": ").append(message)
            if (throwable != null) {
                append('\n')
                append(StringWriter().also { throwable.printStackTrace(PrintWriter(it)) })
            }
        }
        if (priority >= LogPriority.WARN) System.err.println(line)
        synchronized(this) {
            runCatching {
                dir.mkdirs()
                File(dir, "shiro-${now.format(day)}.log").appendText(line + "\n")
            }
        }
    }
}

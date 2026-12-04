package shiro.platform

enum class LogPriority { VERBOSE, DEBUG, INFO, WARN, ERROR }

fun interface LogSink {
    fun log(priority: LogPriority, tag: String, message: String, throwable: Throwable?)
}

/**
 * Where shared code logs to. Each platform installs its sinks at startup; until then nothing is
 * written. [sink] takes the debug logs of [logcat] (on Android, only written when verbose logging
 * is on); [systemSink] takes the logs under a fixed tag of [log], always written.
 */
object ShiroLog {
    val Silent = LogSink { _, _, _, _ -> }

    @Volatile
    var sink: LogSink = Silent

    @Volatile
    var systemSink: LogSink = Silent

    /** For code that logs under a fixed tag, so existing log filters keep working. */
    inline fun log(
        tag: String,
        priority: LogPriority = LogPriority.DEBUG,
        throwable: Throwable? = null,
        message: () -> String,
    ) = write(systemSink, tag, priority, throwable, message)

    @PublishedApi
    internal inline fun write(sink: LogSink, tag: String, priority: LogPriority, throwable: Throwable?, message: () -> String) {
        if (sink === Silent) return
        sink.log(priority, tag, message(), throwable)
    }
}

/** Same shape as the app's logcat helper; the tag is the caller's class name. */
inline fun Any.logcat(
    priority: LogPriority = LogPriority.DEBUG,
    throwable: Throwable? = null,
    message: () -> String = { "" },
) = ShiroLog.write(ShiroLog.sink, javaClass.name.substringAfterLast('.').substringBefore('$'), priority, throwable, message)

package shiro.platform

enum class LogPriority { VERBOSE, DEBUG, INFO, WARN, ERROR }

fun interface LogSink {
    fun log(priority: LogPriority, tag: String, message: String, throwable: Throwable?)
}

/** Where shared code logs to. Each platform installs its sink at startup; until then nothing is written. */
object ShiroLog {
    val Silent = LogSink { _, _, _, _ -> }

    @Volatile
    var sink: LogSink = Silent
}

/** Same shape as the app's logcat helper; the tag is the caller's class name. */
inline fun Any.logcat(
    priority: LogPriority = LogPriority.DEBUG,
    throwable: Throwable? = null,
    message: () -> String = { "" },
) {
    val sink = ShiroLog.sink
    if (sink === ShiroLog.Silent) return
    val tag = javaClass.name.substringAfterLast('.').substringBefore('$')
    sink.log(priority, tag, message(), throwable)
}

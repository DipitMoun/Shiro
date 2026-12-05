package tachiyomi.core.common.util.system

import logcat.LogPriority

actual fun Any.log(level: LogLevel, throwable: Throwable?, message: () -> String) {
    val priority = when (level) {
        LogLevel.VERBOSE -> LogPriority.VERBOSE
        LogLevel.DEBUG -> LogPriority.DEBUG
        LogLevel.INFO -> LogPriority.INFO
        LogLevel.WARN -> LogPriority.WARN
        LogLevel.ERROR -> LogPriority.ERROR
    }
    logcat(priority, throwable, message)
}

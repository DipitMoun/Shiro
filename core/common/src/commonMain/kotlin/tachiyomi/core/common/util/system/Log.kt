package tachiyomi.core.common.util.system

enum class LogLevel { VERBOSE, DEBUG, INFO, WARN, ERROR }

/**
 * Logging usable from shared code. On Android it is the same [logcat] call as the rest of the
 * app (same tag, same output); on desktop it writes to stderr.
 */
expect fun Any.log(level: LogLevel = LogLevel.DEBUG, throwable: Throwable? = null, message: () -> String = { "" })

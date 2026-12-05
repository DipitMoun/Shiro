package tachiyomi.core.common.util.system

import logcat.LogPriority

inline fun Any.logcat(priority: LogPriority = LogPriority.DEBUG, throwable: Throwable? = null, message: () -> String = { "" }) {
    System.err.println("${priority.name[0]}/${this::class.simpleName}: ${message()}" + (throwable?.let { " ($it)" } ?: ""))
}

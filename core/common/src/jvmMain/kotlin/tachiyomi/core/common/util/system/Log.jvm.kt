package tachiyomi.core.common.util.system

actual fun Any.log(level: LogLevel, throwable: Throwable?, message: () -> String) {
    val text = message()
    System.err.println("${level.name[0]}/${this::class.simpleName}: $text" + (throwable?.let { " ($it)" } ?: ""))
}

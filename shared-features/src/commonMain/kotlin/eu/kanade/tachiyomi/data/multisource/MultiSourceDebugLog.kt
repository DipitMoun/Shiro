package eu.kanade.tachiyomi.data.multisource

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Petit journal persistant pour diagnostiquer les résolutions multi-source.
 * Il est lisible via `run-as` en debug et reste local à l'application.
 */
object MultiSourceDebugLog {
    private const val MAX_SIZE_BYTES = 2L * 1024 * 1024

    private val file: File by lazy { multiSourceDebugLogFile() }
    private val formatter = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun log(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (file.length() > MAX_SIZE_BYTES) file.delete()
            val suffix = throwable?.let { " | ${it.javaClass.simpleName}: ${it.message}" }.orEmpty()
            file.appendText("${formatter.format(Date())} [$tag] $message$suffix\n")
        }
    }
}

/** Where the log lives: the app files dir on Android, the data dir on desktop. */
internal expect fun multiSourceDebugLogFile(): File

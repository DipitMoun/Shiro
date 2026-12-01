package eu.kanade.tachiyomi.data.telegram

import android.app.Application
import android.util.Log
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Journal de diagnostic Telegram.
 *
 * `logcat()` ne produit rien en release sauf si les logs verbeux sont activés,
 * donc ce journal passe directement par [Log] (tag [TAG]). Chaque ligne est
 * aussi écrite dans `Android/data/<package>/files/telegram-debug.log` : le
 * tampon de logcat (64 Ko) est vidé en quelques secondes par TDLib.
 *
 * Lire en direct : `adb logcat -s ShiroTg`.
 * Récupérer le fichier : `adb pull /sdcard/Android/data/<package>/files/telegram-debug.log`.
 */
object TelegramLog {
    const val TAG = "ShiroTg"
    private const val MAX_FILE_BYTES = 3L * 1024 * 1024

    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "telegram-log").apply { isDaemon = true }
    }
    private val clock = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
    }

    @Volatile
    private var file: File? = null

    fun i(area: String, message: String) = emit(Log.INFO, area, message, null)

    fun d(area: String, message: String) = emit(Log.DEBUG, area, message, null)

    fun w(area: String, message: String, t: Throwable? = null) = emit(Log.WARN, area, message, t)

    fun e(area: String, message: String, t: Throwable? = null) = emit(Log.ERROR, area, message, t)

    /** Mesure la durée d'un bloc et la consigne, y compris en cas d'exception. */
    inline fun <T> timed(area: String, label: String, block: () -> T): T {
        val start = System.nanoTime()
        return try {
            block().also { i(area, "$label : terminé en ${(System.nanoTime() - start) / 1_000_000} ms") }
        } catch (t: Throwable) {
            w(area, "$label : échec après ${(System.nanoTime() - start) / 1_000_000} ms", t)
            throw t
        }
    }

    /** Coupe un texte long (titres, légendes) pour garder des lignes lisibles. */
    fun clip(text: String?, max: Int = 80): String {
        val t = text?.replace('\n', ' ')?.trim().orEmpty()
        return if (t.length <= max) "\"$t\"" else "\"${t.take(max)}…\""
    }

    private fun emit(priority: Int, area: String, message: String, t: Throwable?) {
        val line = "[$area] $message"
        Log.println(priority, TAG, if (t != null) line + "\n" + Log.getStackTraceString(t) else line)
        val stamp = clock.get()!!.format(Date())
        val level = when (priority) {
            Log.ERROR -> "E"
            Log.WARN -> "W"
            Log.DEBUG -> "D"
            else -> "I"
        }
        val text = buildString {
            append(stamp).append(' ').append(level).append(' ').append(line).append('\n')
            if (t != null) append(Log.getStackTraceString(t))
        }
        runCatching { writer.execute { append(text) } }
    }

    private fun append(text: String) {
        runCatching {
            val target = file ?: run {
                val dir = Injekt.get<Application>().getExternalFilesDir(null) ?: return
                File(dir, "telegram-debug.log").also { file = it }
            }
            if (target.length() > MAX_FILE_BYTES) {
                File(target.parentFile, "telegram-debug.old.log").delete()
                target.renameTo(File(target.parentFile, "telegram-debug.old.log"))
            }
            target.appendText(text)
        }
    }
}

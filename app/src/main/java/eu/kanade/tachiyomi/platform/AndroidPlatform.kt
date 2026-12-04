package eu.kanade.tachiyomi.platform

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import logcat.asLog
import shiro.platform.AppDirectories
import shiro.platform.KeyValueEditor
import shiro.platform.KeyValueStore
import shiro.platform.KeyValueStores
import shiro.platform.LogPriority
import shiro.platform.LogSink
import java.io.File
import logcat.LogPriority as AndroidLogPriority
import logcat.logcat as androidLogcat

/** Opens the same SharedPreferences files the app always used, so stored values carry over. */
class AndroidKeyValueStores(private val context: Context) : KeyValueStores {
    override fun open(name: String): KeyValueStore =
        SharedPreferencesStore(context.getSharedPreferences(name, Context.MODE_PRIVATE))
}

private class SharedPreferencesStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String, default: String?): String? = prefs.getString(key, default)

    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        prefs.getStringSet(key, null)?.toSet() ?: default

    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)

    override fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)

    override fun contains(key: String): Boolean = prefs.contains(key)

    override fun all(): Map<String, Any?> = prefs.all

    override fun edit(block: KeyValueEditor.() -> Unit) {
        prefs.edit {
            object : KeyValueEditor {
                override fun putString(key: String, value: String?) { this@edit.putString(key, value) }
                override fun putStringSet(key: String, value: Set<String>?) { this@edit.putStringSet(key, value) }
                override fun putLong(key: String, value: Long) { this@edit.putLong(key, value) }
                override fun putBoolean(key: String, value: Boolean) { this@edit.putBoolean(key, value) }
                override fun remove(key: String) { this@edit.remove(key) }
                override fun clear() { this@edit.clear() }
            }.block()
        }
    }
}

class AndroidAppDirectories(private val context: Context) : AppDirectories {
    override val dataDir: File get() = context.filesDir
    override val cacheDir: File get() = context.cacheDir
}

/** Sends shared-code logs to the app's logcat, with the same tags and format as before. */
object AndroidLogSink : LogSink {
    override fun log(priority: LogPriority, tag: String, message: String, throwable: Throwable?) {
        val text = buildString {
            append(message)
            if (throwable != null) {
                if (message.isNotBlank()) append('\n')
                append(throwable.asLog())
            }
        }
        androidLogcat(tag, priority.toAndroid()) { text }
    }

    private fun LogPriority.toAndroid() = when (this) {
        LogPriority.VERBOSE -> AndroidLogPriority.VERBOSE
        LogPriority.DEBUG -> AndroidLogPriority.DEBUG
        LogPriority.INFO -> AndroidLogPriority.INFO
        LogPriority.WARN -> AndroidLogPriority.WARN
        LogPriority.ERROR -> AndroidLogPriority.ERROR
    }
}

/** Logs under a fixed tag go straight to android.util.Log, written in release builds too, as before. */
object AndroidSystemLogSink : LogSink {
    override fun log(priority: LogPriority, tag: String, message: String, throwable: Throwable?) {
        when (priority) {
            LogPriority.VERBOSE -> android.util.Log.v(tag, message, throwable)
            LogPriority.DEBUG -> android.util.Log.d(tag, message, throwable)
            LogPriority.INFO -> android.util.Log.i(tag, message, throwable)
            LogPriority.WARN -> android.util.Log.w(tag, message, throwable)
            LogPriority.ERROR -> android.util.Log.e(tag, message, throwable)
        }
    }
}

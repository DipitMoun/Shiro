package android.app

import android.content.ContextWrapper
import android.content.MemorySharedPreferences
import android.content.SharedPreferences
import java.io.File

open class Application(private val root: File = File(System.getProperty("java.io.tmpdir"), "shiro-ext")) : ContextWrapper(null) {
    private val prefs = java.util.concurrent.ConcurrentHashMap<String, SharedPreferences>()
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs.getOrPut(name) { MemorySharedPreferences() }
    override fun getPackageName() = "app.shiro.desktop"
    override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
    override fun getFilesDir() = File(root, "files").apply { mkdirs() }
}

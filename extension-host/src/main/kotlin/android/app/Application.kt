package android.app

import android.content.ContextWrapper
import android.content.FileSharedPreferences
import android.content.SharedPreferences
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The Application extensions get from Injekt. It extends ContextWrapper as on Android:
 * extension bytecode calls ContextWrapper methods on it and the verifier checks the type.
 * Preferences live in `dataDir/prefs/<name>.json`, one store per name.
 */
open class Application(private val dataDir: File, private val cacheDir: File) : ContextWrapper(null) {
    private val prefs = ConcurrentHashMap<String, SharedPreferences>()

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        prefs.getOrPut(name) { FileSharedPreferences(File(dataDir, "prefs/$name.json")) }

    override fun getPackageName() = "app.shiro.desktop"
    override fun getCacheDir() = cacheDir.apply { mkdirs() }
    override fun getFilesDir() = File(dataDir, "files").apply { mkdirs() }
    override fun getApplicationContext() = this
}

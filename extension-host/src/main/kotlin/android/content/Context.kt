package android.content

import java.io.File

abstract class Context {
    abstract fun getSharedPreferences(name: String, mode: Int): SharedPreferences
    abstract fun getPackageName(): String
    abstract fun getCacheDir(): File
    abstract fun getFilesDir(): File
    open fun getApplicationContext(): Context = this
    open fun startActivity(intent: Intent) {}

    companion object {
        const val MODE_PRIVATE = 0
    }
}

open class ContextWrapper(private val base: Context?) : Context() {
    override fun getSharedPreferences(name: String, mode: Int) = base!!.getSharedPreferences(name, mode)
    override fun getPackageName() = base!!.getPackageName()
    override fun getCacheDir() = base!!.getCacheDir()
    override fun getFilesDir() = base!!.getFilesDir()
    override fun startActivity(intent: Intent) = base!!.startActivity(intent)
}

open class Intent {
    private val extras = mutableMapOf<String, String?>()
    var action: String? = null
    open fun setAction(action: String?): Intent { this.action = action; return this }
    open fun putExtra(name: String, value: String?): Intent { extras[name] = value; return this }
    open fun getData(): android.net.Uri? = null
}

class ActivityNotFoundException : RuntimeException()

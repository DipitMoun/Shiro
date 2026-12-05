package eu.kanade.tachiyomi.ui.browse.catalog

import eu.kanade.shared.SharedDesktop
import java.io.File
import java.util.Properties

internal actual object AiringCacheStore {
    private val lock = Any()
    private val file get() = File(SharedDesktop.dataDir, "airing_cache.properties")

    private fun load(): Properties = Properties().apply {
        file.takeIf { it.isFile }?.inputStream()?.use { load(it) }
    }

    actual fun get(key: String): String? = synchronized(lock) { load().getProperty(key) }

    actual fun put(key: String, value: String) {
        synchronized(lock) {
            val props = load()
            props.setProperty(key, value)
            file.parentFile?.mkdirs()
            file.outputStream().use { props.store(it, null) }
        }
    }
}

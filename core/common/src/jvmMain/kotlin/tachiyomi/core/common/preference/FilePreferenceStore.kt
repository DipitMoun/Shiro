package tachiyomi.core.common.preference

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.io.File
import java.util.Properties

/**
 * Desktop preferences, kept in one properties file (the Android app uses SharedPreferences).
 * Every value is stored as text and read back with the type its preference asks for.
 */
class FilePreferenceStore(private val file: File) : PreferenceStore {

    private val lock = Any()
    private val values = Properties().apply {
        file.takeIf { it.isFile }?.inputStream()?.use { load(it) }
    }
    private val keyChanges = MutableSharedFlow<String>(extraBufferCapacity = 64)

    override fun getString(key: String, defaultValue: String): Preference<String> =
        FilePreference(key, defaultValue, { it }, { it })

    override fun getLong(key: String, defaultValue: Long): Preference<Long> =
        FilePreference(key, defaultValue, { it.toString() }, { it.toLongOrNull() })

    override fun getInt(key: String, defaultValue: Int): Preference<Int> =
        FilePreference(key, defaultValue, { it.toString() }, { it.toIntOrNull() })

    override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
        FilePreference(key, defaultValue, { it.toString() }, { it.toFloatOrNull() })

    override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
        FilePreference(key, defaultValue, { it.toString() }, { it.toBooleanStrictOrNull() })

    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
        FilePreference(
            key,
            defaultValue,
            { set -> set.joinToString(SET_SEPARATOR) },
            { raw -> if (raw.isEmpty()) emptySet() else raw.split(SET_SEPARATOR).toSet() },
        )

    override fun <T> getObject(
        key: String,
        defaultValue: T,
        serializer: (T) -> String,
        deserializer: (String) -> T,
    ): Preference<T> = FilePreference(key, defaultValue, serializer) { runCatching { deserializer(it) }.getOrNull() }

    override fun getAll(): Map<String, *> = synchronized(lock) { values.stringPropertyNames().associateWith { values.getProperty(it) } }

    private fun read(key: String): String? = synchronized(lock) { values.getProperty(key) }

    private fun write(key: String, raw: String?) {
        synchronized(lock) {
            if (raw == null) values.remove(key) else values.setProperty(key, raw)
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.outputStream().use { values.store(it, null) }
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }
        keyChanges.tryEmit(key)
    }

    private inner class FilePreference<T>(
        private val key: String,
        private val defaultValue: T,
        private val serialize: (T) -> String,
        private val deserialize: (String) -> T?,
    ) : Preference<T> {
        override fun key(): String = key

        override fun get(): T = read(key)?.let(deserialize) ?: defaultValue

        override fun set(value: T) = write(key, serialize(value))

        override fun isSet(): Boolean = read(key) != null

        override fun delete() = write(key, null)

        override fun defaultValue(): T = defaultValue

        override fun changes(): Flow<T> = keyChanges
            .filter { it == key }
            .onStart { emit(key) }
            .map { get() }

        override fun stateIn(scope: CoroutineScope): StateFlow<T> =
            changes().stateIn(scope, SharingStarted.Eagerly, get())
    }

    private companion object {
        // Unit separator: never typed in a source name or a language code.
        const val SET_SEPARATOR = "\u001F"
    }
}

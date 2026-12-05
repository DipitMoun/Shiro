package android.content

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * SharedPreferences kept in one JSON file. Each entry stores its type so an Int read back
 * is an Int, as on Android. Writes go through a temp file and an atomic move.
 */
class FileSharedPreferences(private val file: File) : SharedPreferences {
    private val values = ConcurrentHashMap<String, Any>(read())
    private val listeners = CopyOnWriteArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()
    private val lock = Any()

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> value(key: String, def: T): T = (values[key] as? T) ?: def

    override fun getAll(): Map<String, *> = HashMap(values)
    override fun getString(key: String, defValue: String?): String? = value(key, defValue)
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        (values[key] as? Set<String>)?.toSet() ?: defValues
    override fun getInt(key: String, defValue: Int): Int = (values[key] as? Number)?.toInt() ?: defValue
    override fun getLong(key: String, defValue: Long): Long = (values[key] as? Number)?.toLong() ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = (values[key] as? Number)?.toFloat() ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = value(key, defValue)
    override fun contains(key: String): Boolean = values.containsKey(key)

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners.addIfAbsent(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners.remove(listener)
    }

    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private var clear = false

        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = apply { pending[key] = values?.toSet() }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { pending[key] = null }
        override fun clear() = apply { clear = true }

        override fun commit(): Boolean {
            val changed: List<String>
            synchronized(lock) {
                if (clear) values.clear()
                pending.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
                changed = pending.keys.toList()
                write()
            }
            changed.forEach { key -> listeners.forEach { it.onSharedPreferenceChanged(this@FileSharedPreferences, key) } }
            return true
        }

        override fun apply() {
            commit()
        }
    }

    private fun write() {
        val json = buildJsonObject {
            values.forEach { (key, v) ->
                val (type, element) = when (v) {
                    is String -> "string" to JsonPrimitive(v)
                    is Int -> "int" to JsonPrimitive(v)
                    is Long -> "long" to JsonPrimitive(v)
                    is Float -> "float" to JsonPrimitive(v)
                    is Boolean -> "boolean" to JsonPrimitive(v)
                    is Set<*> -> "set" to JsonArray(v.map { JsonPrimitive(it.toString()) })
                    else -> return@forEach
                }
                put(key, JsonObject(mapOf("type" to JsonPrimitive(type), "value" to element)))
            }
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.toString())
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun read(): Map<String, Any> {
        if (!file.exists()) return emptyMap()
        val root = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return emptyMap()
        return root.mapNotNull { (key, entry) ->
            runCatching {
                val obj = entry.jsonObject
                val v = obj.getValue("value")
                val value: Any = when (obj.getValue("type").jsonPrimitive.content) {
                    "string" -> v.jsonPrimitive.content
                    "int" -> v.jsonPrimitive.int
                    "long" -> v.jsonPrimitive.long
                    "float" -> v.jsonPrimitive.float
                    "boolean" -> v.jsonPrimitive.boolean
                    "set" -> v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                    else -> return@mapNotNull null
                }
                key to value
            }.getOrNull()
        }.toMap()
    }
}

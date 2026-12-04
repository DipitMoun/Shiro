package shiro.desktop.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import shiro.platform.KeyValueEditor
import shiro.platform.KeyValueStore
import shiro.platform.KeyValueStores
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Settings of the desktop app: one small JSON file per store, written whole on every edit
 * through a temporary file so a crash never leaves half a file. Values are typed by their
 * JSON form: a string, a number (always a Long), a boolean or an array of strings.
 */
class FileKeyValueStore(private val file: File) : KeyValueStore {

    private val values: MutableMap<String, Any> = ConcurrentHashMap(read())

    override fun getString(key: String, default: String?): String? = values[key] as? String ?: default

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        (values[key] as? Set<String>)?.toSet() ?: default

    override fun getLong(key: String, default: Long): Long = values[key] as? Long ?: default

    override fun getBoolean(key: String, default: Boolean): Boolean = values[key] as? Boolean ?: default

    override fun contains(key: String): Boolean = values.containsKey(key)

    override fun all(): Map<String, Any?> = values.mapValues { (_, value) -> if (value is Set<*>) value.toSet() else value }

    @Synchronized
    override fun edit(block: KeyValueEditor.() -> Unit) {
        val changes = linkedMapOf<String, Any?>()
        var clear = false
        object : KeyValueEditor {
            override fun putString(key: String, value: String?) { changes[key] = value }
            override fun putStringSet(key: String, value: Set<String>?) { changes[key] = value?.toSet() }
            override fun putLong(key: String, value: Long) { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) { changes[key] = value }
            override fun remove(key: String) { changes[key] = null }
            override fun clear() { clear = true }
        }.block()
        if (clear) values.clear()
        for ((key, value) in changes) {
            if (value == null) values.remove(key) else values[key] = value
        }
        write()
    }

    private fun read(): Map<String, Any> {
        if (!file.exists()) return emptyMap()
        val root = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return emptyMap()
        return root.mapNotNull { (key, element) -> decode(element)?.let { key to it } }.toMap()
    }

    private fun decode(element: JsonElement): Any? = when (element) {
        is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.toSet()
        is JsonPrimitive -> when {
            element.isString -> element.content
            element.booleanOrNull != null -> element.booleanOrNull
            else -> element.longOrNull
        }
        else -> null
    }

    private fun write() {
        val json = JsonObject(
            values.mapValues { (_, value) ->
                when (value) {
                    is String -> JsonPrimitive(value)
                    is Long -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    is Set<*> -> JsonArray(value.map { JsonPrimitive(it as String) })
                    else -> JsonPrimitive(value.toString())
                }
            },
        )
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.toString())
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}

/** Every store lives in [dir] as `<name>.json`; the same name always gives the same instance. */
class FileKeyValueStores(private val dir: File) : KeyValueStores {
    private val stores = ConcurrentHashMap<String, FileKeyValueStore>()

    override fun open(name: String): KeyValueStore = stores.getOrPut(name) { FileKeyValueStore(File(dir, "$name.json")) }
}

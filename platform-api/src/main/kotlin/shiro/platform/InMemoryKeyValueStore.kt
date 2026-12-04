package shiro.platform

import java.util.concurrent.ConcurrentHashMap

/** A store kept in memory only: for tests, and for the desktop app until it has its own. */
class InMemoryKeyValueStore : KeyValueStore {
    private val values = ConcurrentHashMap<String, Any>()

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
        val changes = mutableMapOf<String, Any?>()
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
    }
}

class InMemoryKeyValueStores : KeyValueStores {
    private val stores = ConcurrentHashMap<String, InMemoryKeyValueStore>()

    override fun open(name: String): KeyValueStore = stores.getOrPut(name) { InMemoryKeyValueStore() }
}

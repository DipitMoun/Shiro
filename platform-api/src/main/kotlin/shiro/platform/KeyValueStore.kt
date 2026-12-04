package shiro.platform

/**
 * A named set of small settings, like Android's SharedPreferences, which backs it on Android
 * so existing files are read as they are. Only the operations the shared code needs.
 */
interface KeyValueStore {
    fun getString(key: String, default: String?): String?
    fun getStringSet(key: String, default: Set<String>): Set<String>
    fun getLong(key: String, default: Long): Long
    fun getBoolean(key: String, default: Boolean): Boolean
    fun contains(key: String): Boolean
    fun all(): Map<String, Any?>

    /** Applies the changes together; like SharedPreferences.edit {}, the write to disk may happen later. */
    fun edit(block: KeyValueEditor.() -> Unit)
}

interface KeyValueEditor {
    /** A null value removes the key. */
    fun putString(key: String, value: String?)

    /** A null value removes the key. */
    fun putStringSet(key: String, value: Set<String>?)
    fun putLong(key: String, value: Long)
    fun putBoolean(key: String, value: Boolean)
    fun remove(key: String)

    /** Removes every key, before the other changes of the same edit are applied. */
    fun clear()
}

fun interface KeyValueStores {
    fun open(name: String): KeyValueStore
}

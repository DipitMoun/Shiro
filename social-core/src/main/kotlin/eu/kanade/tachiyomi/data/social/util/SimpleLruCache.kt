package eu.kanade.tachiyomi.data.social.util

/** android.util.LruCache without Android: keeps the most recently used entries up to [maxSize]. */
class SimpleLruCache<K : Any, V : Any>(
    private val maxSize: Int,
    private val sizeOf: (K, V) -> Int = { _, _ -> 1 },
) {
    private val entries = LinkedHashMap<K, V>(16, 0.75f, true)
    private var size = 0

    @Synchronized
    fun get(key: K): V? = entries[key]

    @Synchronized
    fun put(key: K, value: V) {
        entries.remove(key)?.let { size -= sizeOf(key, it) }
        entries[key] = value
        size += sizeOf(key, value)
        val iterator = entries.entries.iterator()
        while (size > maxSize && iterator.hasNext()) {
            val eldest = iterator.next()
            size -= sizeOf(eldest.key, eldest.value)
            iterator.remove()
        }
    }
}

package eu.kanade.tachiyomi.data.social.util

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SimpleLruCacheTest {

    @Test
    fun `evicts the least recently used entry`() {
        val cache = SimpleLruCache<String, Int>(maxSize = 2)
        cache.put("a", 1)
        cache.put("b", 2)
        cache.put("c", 3)
        cache.get("a") shouldBe null
        cache.get("b") shouldBe 2
        cache.get("c") shouldBe 3
    }

    @Test
    fun `get refreshes an entry`() {
        val cache = SimpleLruCache<String, Int>(maxSize = 2)
        cache.put("a", 1)
        cache.put("b", 2)
        cache.get("a")
        cache.put("c", 3)
        cache.get("a") shouldBe 1
        cache.get("b") shouldBe null
    }

    @Test
    fun `size counts what sizeOf returns`() {
        val cache = SimpleLruCache<String, ByteArray>(maxSize = 10) { _, value -> value.size }
        cache.put("a", ByteArray(6))
        cache.put("b", ByteArray(6))
        cache.get("a") shouldBe null
        cache.get("b")?.size shouldBe 6
    }

    @Test
    fun `an entry bigger than the cache empties it, like android LruCache`() {
        val cache = SimpleLruCache<String, ByteArray>(maxSize = 10) { _, value -> value.size }
        cache.put("a", ByteArray(4))
        cache.put("big", ByteArray(11))
        cache.get("big") shouldBe null
        cache.get("a") shouldBe null
    }
}

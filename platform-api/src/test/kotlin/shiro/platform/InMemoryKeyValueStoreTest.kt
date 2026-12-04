package shiro.platform

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class InMemoryKeyValueStoreTest {

    @Test
    fun `returns defaults for missing keys`() {
        val store = InMemoryKeyValueStore()
        store.getString("a", "d") shouldBe "d"
        store.getString("a", null) shouldBe null
        store.getStringSet("a", setOf("x")) shouldBe setOf("x")
        store.getLong("a", 7L) shouldBe 7L
        store.getBoolean("a", true) shouldBe true
        store.contains("a") shouldBe false
    }

    @Test
    fun `edit writes every type and remove deletes`() {
        val store = InMemoryKeyValueStore()
        store.edit {
            putString("s", "v")
            putStringSet("set", setOf("a", "b"))
            putLong("l", 42L)
            putBoolean("b", true)
        }
        store.getString("s", null) shouldBe "v"
        store.getStringSet("set", emptySet()) shouldBe setOf("a", "b")
        store.getLong("l", 0L) shouldBe 42L
        store.getBoolean("b", false) shouldBe true
        store.all() shouldBe mapOf("s" to "v", "set" to setOf("a", "b"), "l" to 42L, "b" to true)

        store.edit { remove("s") }
        store.contains("s") shouldBe false
        store.getString("s", "d") shouldBe "d"
    }

    @Test
    fun `putting null removes the key`() {
        val store = InMemoryKeyValueStore()
        store.edit {
            putString("s", "v")
            putStringSet("set", setOf("a"))
        }
        store.edit {
            putString("s", null)
            putStringSet("set", null)
        }
        store.all().shouldBeEmpty()
    }

    @Test
    fun `clear empties the store`() {
        val store = InMemoryKeyValueStore()
        store.edit {
            putString("s", "v")
            putLong("l", 1L)
        }
        store.edit { clear() }
        store.all().shouldBeEmpty()
    }

    @Test
    fun `string sets are copied, not shared`() {
        val store = InMemoryKeyValueStore()
        val written = mutableSetOf("a")
        store.edit { putStringSet("set", written) }
        written += "b"
        store.getStringSet("set", emptySet()) shouldBe setOf("a")

        val read = store.getStringSet("set", emptySet())
        runCatching { (read as? MutableSet<String>)?.add("c") }
        store.getStringSet("set", emptySet()) shouldBe setOf("a")
    }

    @Test
    fun `stores with different names are independent`() {
        val stores = InMemoryKeyValueStores()
        stores.open("one").edit { putString("k", "1") }
        stores.open("two").getString("k", null) shouldBe null
        stores.open("one").getString("k", null) shouldBe "1"
        stores.open("two").all().keys.shouldBeEmpty()
    }
}

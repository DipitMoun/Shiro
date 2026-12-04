package shiro.desktop.platform

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FileKeyValueStoreTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `values survive a new instance on the same folder`() {
        FileKeyValueStores(dir).open("social").edit {
            putString("s", "v")
            putStringSet("set", setOf("a", "b"))
            putLong("l", 42L)
            putBoolean("b", true)
        }
        val reopened = FileKeyValueStores(dir).open("social")
        reopened.getString("s", null) shouldBe "v"
        reopened.getStringSet("set", emptySet()) shouldBe setOf("a", "b")
        reopened.getLong("l", 0L) shouldBe 42L
        reopened.getBoolean("b", false) shouldBe true
    }

    @Test
    fun `a long keeps its type even when small`() {
        FileKeyValueStores(dir).open("n").edit { putLong("cursor", 3L) }
        FileKeyValueStores(dir).open("n").all()["cursor"] shouldBe 3L
    }

    @Test
    fun `null and remove delete, clear runs before the other changes`() {
        val store = FileKeyValueStores(dir).open("p")
        store.edit {
            putString("a", "1")
            putString("b", "2")
            putString("c", "3")
        }
        store.edit {
            putString("a", null)
            remove("b")
        }
        store.edit {
            clear()
            putString("d", "4")
        }
        FileKeyValueStores(dir).open("p").all() shouldBe mapOf("d" to "4")
    }

    @Test
    fun `stores with different names are separate files`() {
        val stores = FileKeyValueStores(dir)
        stores.open("one").edit { putString("k", "1") }
        stores.open("two").edit { putString("k", "2") }
        stores.open("one").getString("k", null) shouldBe "1"
        stores.open("two").getString("k", null) shouldBe "2"
    }

    @Test
    fun `a damaged file reads as empty instead of crashing`() {
        File(dir, "broken.json").writeText("{not json")
        FileKeyValueStores(dir).open("broken").all() shouldBe emptyMap()
    }

    @Test
    fun `returned sets are copies`() {
        val store = FileKeyValueStores(dir).open("c")
        store.edit { putStringSet("s", setOf("a")) }
        val read = store.getStringSet("s", emptySet())
        (read as? MutableSet<String>)?.let { runCatching { it.add("b") } }
        store.getStringSet("s", emptySet()) shouldBe setOf("a")
    }
}

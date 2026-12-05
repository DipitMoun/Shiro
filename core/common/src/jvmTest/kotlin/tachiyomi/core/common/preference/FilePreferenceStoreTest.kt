package tachiyomi.core.common.preference

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FilePreferenceStoreTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `values survive a new store on the same file`() {
        val file = File(dir, "prefs.json")
        FilePreferenceStore(file).apply {
            getString("s").set("hello")
            getInt("i").set(4)
            getLong("l").set(9_000_000_000L)
            getFloat("f").set(1.5f)
            getBoolean("b").set(true)
            getStringSet("set").set(setOf("a", "b"))
        }
        val reopened = FilePreferenceStore(file)
        reopened.getString("s").get() shouldBe "hello"
        reopened.getInt("i").get() shouldBe 4
        reopened.getLong("l").get() shouldBe 9_000_000_000L
        reopened.getFloat("f").get() shouldBe 1.5f
        reopened.getBoolean("b").get() shouldBe true
        reopened.getStringSet("set").get() shouldBe setOf("a", "b")
    }

    @Test
    fun `unset key gives the default and delete restores it`() {
        val store = FilePreferenceStore(File(dir, "prefs.json"))
        val pref = store.getInt("columns", 3)
        pref.isSet() shouldBe false
        pref.get() shouldBe 3
        pref.set(5)
        pref.isSet() shouldBe true
        pref.delete()
        pref.get() shouldBe 3
    }

    @Test
    fun `changes emits the current value then each new one`() = runBlocking<Unit> {
        val store = FilePreferenceStore(File(dir, "prefs.json"))
        val pref = store.getBoolean("flag")
        pref.changes().first() shouldBe false
        val seen = async { pref.changes().take(2).toList() }
        delay(100)
        pref.set(true)
        seen.await() shouldBe listOf(false, true)
    }

    @Test
    fun `objects go through their serializer`() {
        val file = File(dir, "prefs.json")
        FilePreferenceStore(file).getObject("o", 0, { it.toString() }, { it.toInt() }).set(42)
        FilePreferenceStore(file).getObject("o", 0, { it.toString() }, { it.toInt() }).get() shouldBe 42
    }
}

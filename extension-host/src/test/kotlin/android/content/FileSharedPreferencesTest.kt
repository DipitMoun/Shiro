package android.content

import android.app.Application
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FileSharedPreferencesTest {
    @TempDir lateinit var dir: File
    private val file get() = File(dir, "source_42.json")

    @Test
    fun `values of every type survive a new instance`() {
        FileSharedPreferences(file).edit()
            .putString("quality", "1080p")
            .putInt("count", 3)
            .putLong("since", 1_700_000_000_000L)
            .putFloat("speed", 1.5f)
            .putBoolean("dub", true)
            .putStringSet("hosters", setOf("Uqload", "VidMoly"))
            .apply()

        val reread = FileSharedPreferences(file)
        reread.getString("quality", null) shouldBe "1080p"
        reread.getInt("count", 0) shouldBe 3
        reread.getLong("since", 0) shouldBe 1_700_000_000_000L
        reread.getFloat("speed", 0f) shouldBe 1.5f
        reread.getBoolean("dub", false) shouldBe true
        reread.getStringSet("hosters", null) shouldBe setOf("Uqload", "VidMoly")
        reread.getString("missing", "def") shouldBe "def"
        reread.contains("quality") shouldBe true
    }

    @Test
    fun `remove and clear`() {
        val prefs = FileSharedPreferences(file)
        prefs.edit().putString("a", "1").putString("b", "2").commit() shouldBe true
        prefs.edit().remove("a").apply()
        FileSharedPreferences(file).getAll() shouldBe mapOf("b" to "2")
        prefs.edit().clear().putString("c", "3").apply()
        FileSharedPreferences(file).getAll() shouldBe mapOf("c" to "3")
    }

    @Test
    fun `listeners hear the changed keys`() {
        val prefs = FileSharedPreferences(file)
        val heard = mutableListOf<String?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> heard += key }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        prefs.edit().putString("a", "1").apply()
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        prefs.edit().putString("b", "2").apply()
        heard shouldBe listOf("a")
    }

    @Test
    fun `the application hands out one store per name under prefs`() {
        val app = Application(dataDir = File(dir, "data"), cacheDir = File(dir, "cache"))
        val prefs = app.getSharedPreferences("source_7", Context.MODE_PRIVATE)
        prefs shouldBeSameInstanceAs app.getSharedPreferences("source_7", Context.MODE_PRIVATE)
        prefs.edit().putString("k", "v").apply()
        File(dir, "data/prefs/source_7.json").exists() shouldBe true
    }
}

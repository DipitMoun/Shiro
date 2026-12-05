package shiro.extensions

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ExtensionHostTest {
    @TempDir lateinit var dir: File
    private fun host() = ExtensionHost(File(dir, "data"), File(dir, "cache"))

    @Test
    fun `repos are kept as base urls across restarts`() {
        host().apply {
            addRepo("https://example.com/repo/index.min.json")
            addRepo("https://example.com/repo/")
            addRepo("https://other.org/r")
        }
        val again = host()
        again.repos.value shouldBe listOf("https://example.com/repo", "https://other.org/r")
        again.removeRepo("https://example.com/repo/index.min.json")
        host().repos.value shouldBe listOf("https://other.org/r")
    }

    @Test
    fun `a repo must be a web address`() {
        shouldThrow<IllegalArgumentException> { host().addRepo("file:///etc/passwd") }
    }

    @Test
    fun `a broken install is reported, not fatal`() = runTest {
        File(dir, "data/installed/eu.broken").mkdirs()
        File(dir, "data/installed/eu.broken/ext.apk").writeText("not a zip")
        val host = host()
        host.loadInstalled()
        host.installed.value shouldBe emptyList()
        host.failed.value.single().pkgName shouldBe "eu.broken"
    }
}

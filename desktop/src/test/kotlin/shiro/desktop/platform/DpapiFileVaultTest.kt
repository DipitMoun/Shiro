package shiro.desktop.platform

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.File

@EnabledOnOs(OS.WINDOWS)
class DpapiFileVaultTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `the secret round-trips and is not stored in clear`() {
        val secret = ByteArray(32) { (it * 7).toByte() }
        val file = File(dir, "key.dpapi")
        DpapiFileVault(file).write(secret)
        DpapiFileVault(file).read()!!.toList() shouldBe secret.toList()
        file.readBytes().toList().windowed(secret.size).any { it == secret.toList() } shouldBe false
    }

    @Test
    fun `nothing stored reads as null`() {
        DpapiFileVault(File(dir, "none.dpapi")).read() shouldBe null
    }
}

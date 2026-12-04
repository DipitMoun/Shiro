package shiro.desktop.platform

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DesktopMatrixStoreKeysTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `the passphrase is created once and then read back`() {
        val first = DesktopMatrixStoreKeys(dir).getPassphrase()
        val second = DesktopMatrixStoreKeys(dir).getPassphrase()
        first.size shouldBe 32
        second.toList() shouldBe first.toList()
    }

    @Test
    fun `two installs get different passphrases`() {
        val a = DesktopMatrixStoreKeys(File(dir, "a")).getPassphrase()
        val b = DesktopMatrixStoreKeys(File(dir, "b")).getPassphrase()
        a.toList() shouldNotBe b.toList()
    }
}

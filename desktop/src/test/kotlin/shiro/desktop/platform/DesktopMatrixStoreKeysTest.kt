package shiro.desktop.platform

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Base64

class DesktopMatrixStoreKeysTest {

    @TempDir
    lateinit var dir: File

    private class MemoryVault(var secret: ByteArray? = null, val failWrites: Boolean = false) : SecretVault {
        override val name = "memory"
        override fun read(): ByteArray? = secret?.copyOf()
        override fun write(secret: ByteArray) {
            if (failWrites) throw IllegalStateException("no keychain")
            this.secret = secret.copyOf()
        }
    }

    @Test
    fun `the passphrase is created once in the vault and then read back`() {
        val vault = MemoryVault()
        val first = DesktopMatrixStoreKeys(dir, vault).getPassphrase()
        val second = DesktopMatrixStoreKeys(dir, vault).getPassphrase()
        first.size shouldBe 32
        second.toList() shouldBe first.toList()
        File(dir, "matrix-store.key").exists() shouldBe false
    }

    @Test
    fun `two installs get different passphrases`() {
        val a = DesktopMatrixStoreKeys(File(dir, "a"), MemoryVault()).getPassphrase()
        val b = DesktopMatrixStoreKeys(File(dir, "b"), MemoryVault()).getPassphrase()
        a.toList() shouldNotBe b.toList()
    }

    @Test
    fun `a key from the plain file moves to the vault unchanged and the file goes`() {
        val old = ByteArray(32) { it.toByte() }
        File(dir, "matrix-store.key").writeText(Base64.getEncoder().encodeToString(old))
        val vault = MemoryVault()
        DesktopMatrixStoreKeys(dir, vault).getPassphrase().toList() shouldBe old.toList()
        vault.secret!!.toList() shouldBe old.toList()
        File(dir, "matrix-store.key").exists() shouldBe false
    }

    @Test
    fun `without a usable vault the key stays in the plain file`() {
        val vault = MemoryVault(failWrites = true)
        val first = DesktopMatrixStoreKeys(dir, vault).getPassphrase()
        File(dir, "matrix-store.key").exists() shouldBe true
        DesktopMatrixStoreKeys(dir, vault).getPassphrase().toList() shouldBe first.toList()
    }

    @Test
    fun `a plain file kept because the vault failed is not lost on the next start`() {
        val old = ByteArray(32) { 3 }
        File(dir, "matrix-store.key").writeText(Base64.getEncoder().encodeToString(old))
        DesktopMatrixStoreKeys(dir, MemoryVault(failWrites = true)).getPassphrase().toList() shouldBe old.toList()
        File(dir, "matrix-store.key").exists() shouldBe true
    }

    @Test
    fun `a vault that cannot be read is never overwritten with a new key`() {
        val kept = ByteArray(32) { 9 }
        val vault = object : SecretVault {
            override val name = "locked"
            var written: ByteArray? = null
            override fun read(): ByteArray? = throw IllegalStateException("locked")
            override fun write(secret: ByteArray) { written = secret }
        }
        runCatching { DesktopMatrixStoreKeys(dir, vault).getPassphrase() }.isFailure shouldBe true
        vault.written shouldBe null
        kept.size shouldBe 32
    }
}

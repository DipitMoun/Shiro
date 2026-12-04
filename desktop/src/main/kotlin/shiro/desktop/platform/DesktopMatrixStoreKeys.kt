package shiro.desktop.platform

import eu.kanade.tachiyomi.data.social.platform.MatrixStoreKeys
import shiro.platform.LogPriority
import shiro.platform.logcat
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import java.util.Base64

/** The system vault holds the key but cannot be read now; retrying later may work. */
class MatrixStoreKeyUnavailable(vault: String, cause: Throwable) : IllegalStateException("$vault cannot be read", cause)

/**
 * The passphrase of the local Matrix store, made once per install and kept by the system
 * vault ([SecretVaults]). A key from the plain file of the first desktop builds moves to the
 * vault unchanged: a new key would make the store unreadable and sign the user out. Where no
 * vault works (a Linux without secret-tool), the key stays in a file only the user can read.
 */
class DesktopMatrixStoreKeys(
    private val dataDir: File,
    private val vault: SecretVault = SecretVaults.forCurrentSystem(dataDir),
) : MatrixStoreKeys {

    private val plainFile get() = File(dataDir, "matrix-store.key")

    @Synchronized
    override fun getPassphrase(): ByteArray {
        // A vault that fails to answer (a locked keychain) may still hold the key: never replace it then.
        val stored = try {
            vault.read()
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "${vault.name}: read failed" }
            readPlain()?.let { return it }
            throw MatrixStoreKeyUnavailable(vault.name, e)
        }?.takeIf { it.size == KEY_BYTES }
        if (stored != null) return stored

        val key = readPlain() ?: ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        val kept = runCatching { vault.write(key) }
            .onFailure { logcat(LogPriority.WARN, it) { "${vault.name}: write failed, key kept in a file" } }
            .isSuccess
        if (kept) {
            plainFile.delete()
        } else if (!plainFile.exists()) {
            writePlain(key)
        }
        return key
    }

    private fun readPlain(): ByteArray? = plainFile.takeIf { it.exists() }?.let { file ->
        runCatching { Base64.getDecoder().decode(file.readText().trim()) }.getOrNull()?.takeIf { it.size == KEY_BYTES }
    }

    private fun writePlain(key: ByteArray) {
        dataDir.mkdirs()
        plainFile.writeText(Base64.getEncoder().encodeToString(key))
        runCatching {
            Files.setPosixFilePermissions(plainFile.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE))
        }
    }

    private companion object {
        const val KEY_BYTES = 32
    }
}

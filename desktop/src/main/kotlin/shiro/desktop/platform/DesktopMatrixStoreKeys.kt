package shiro.desktop.platform

import eu.kanade.tachiyomi.data.social.platform.MatrixStoreKeys
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import java.util.Base64

/**
 * The passphrase of the local Matrix store, made once per install and kept in a file only
 * the user can read. The system keychain (Windows Credential Manager, macOS Keychain,
 * Secret Service) is the next step; the file keeps the store usable until then.
 */
class DesktopMatrixStoreKeys(private val dataDir: File) : MatrixStoreKeys {

    private val file get() = File(dataDir, "matrix-store.key")

    @Synchronized
    override fun getPassphrase(): ByteArray {
        file.takeIf { it.exists() }?.let { existing ->
            runCatching { Base64.getDecoder().decode(existing.readText().trim()) }
                .getOrNull()
                ?.takeIf { it.size == KEY_BYTES }
                ?.let { return it }
        }
        val key = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        dataDir.mkdirs()
        file.writeText(Base64.getEncoder().encodeToString(key))
        restrictToOwner(file)
        return key
    }

    private fun restrictToOwner(file: File) {
        runCatching {
            Files.setPosixFilePermissions(file.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE))
        }.onFailure {
            // Windows: the file sits in the user's own AppData, which other accounts cannot read.
            file.setReadable(false, false)
            file.setReadable(true, true)
        }
    }

    private companion object {
        const val KEY_BYTES = 32
    }
}

package shiro.desktop.platform

import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Where the system keeps a small secret for the current user. */
interface SecretVault {
    val name: String

    /** The stored secret, or null when there is none. Throws when the vault cannot be read. */
    fun read(): ByteArray?

    /** Throws when the vault cannot take it: the caller then keeps the secret elsewhere. */
    fun write(secret: ByteArray)
}

object SecretVaults {
    private const val SERVICE = "Shiro"
    private const val ACCOUNT = "matrix-store"

    fun forCurrentSystem(dataDir: File): SecretVault {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when {
            os.startsWith("windows") -> DpapiFileVault(File(dataDir, "matrix-store.key.dpapi"))
            os.startsWith("mac") -> MacKeychainVault(SERVICE, ACCOUNT)
            else -> SecretToolVault(SERVICE, ACCOUNT)
        }
    }
}

/**
 * Windows: the secret is encrypted with DPAPI, so only this Windows account on this machine
 * can decrypt the file, as with the Credential Manager.
 */
class DpapiFileVault(private val file: File) : SecretVault {
    override val name = "Windows DPAPI"

    override fun read(): ByteArray? = file.takeIf { it.exists() }?.let { Crypt32Util.cryptUnprotectData(it.readBytes()) }

    override fun write(secret: ByteArray) {
        val sealed = Crypt32Util.cryptProtectData(secret)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(sealed)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "cannot write ${file.name}" }
        }
    }
}

/** macOS: a generic password in the login Keychain. */
class MacKeychainVault(private val service: String, private val account: String) : SecretVault {
    override val name = "macOS Keychain"

    override fun read(): ByteArray? {
        val result = run("security", "find-generic-password", "-s", service, "-a", account, "-w")
        // 44: no such item.
        if (result.code == 44) return null
        check(result.code == 0) { "security exited with ${result.code}" }
        return Base64.getDecoder().decode(result.out.trim())
    }

    override fun write(secret: ByteArray) {
        val result = run(
            "security", "add-generic-password", "-U", "-s", service, "-a", account,
            "-w", Base64.getEncoder().encodeToString(secret),
        )
        check(result.code == 0) { "security exited with ${result.code}" }
    }
}

/** Linux: the Secret Service (GNOME Keyring, KWallet) through secret-tool, when it is installed. */
class SecretToolVault(private val service: String, private val account: String) : SecretVault {
    override val name = "Secret Service"

    override fun read(): ByteArray? {
        val result = run("secret-tool", "lookup", "service", service, "account", account)
        if (result.code != 0 || result.out.isBlank()) return null
        return Base64.getDecoder().decode(result.out.trim())
    }

    override fun write(secret: ByteArray) {
        // The secret goes through stdin, never on the command line.
        val result = run(
            "secret-tool", "store", "--label=Shiro Matrix store", "service", service, "account", account,
            input = Base64.getEncoder().encodeToString(secret),
        )
        check(result.code == 0) { "secret-tool exited with ${result.code}" }
    }
}

private class Run(val code: Int, val out: String)

private fun run(vararg command: String, input: String? = null): Run {
    val process = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    process.outputStream.use { stream -> input?.let { stream.write(it.toByteArray()) } }
    val out = process.inputStream.bufferedReader().readText()
    check(process.waitFor(15, TimeUnit.SECONDS)) { "${command.first()} did not answer" }
    return Run(process.exitValue(), out)
}

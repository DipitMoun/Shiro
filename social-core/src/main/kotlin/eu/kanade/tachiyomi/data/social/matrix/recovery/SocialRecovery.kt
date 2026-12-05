package eu.kanade.tachiyomi.data.social.matrix.recovery

import eu.kanade.tachiyomi.data.social.matrix.SocialError
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.EnableRecoveryProgress
import org.matrix.rustcomponents.sdk.EnableRecoveryProgressListener
import org.matrix.rustcomponents.sdk.RecoveryState
import org.matrix.rustcomponents.sdk.RecoveryStateListener
import org.matrix.rustcomponents.sdk.TaskHandle
import shiro.platform.LogPriority
import shiro.platform.logcat

/** The recovery key as people type it: 48 base58 characters, shown in groups of four. */
object RecoveryKeys {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private const val LENGTH = 48

    fun normalize(raw: String): String = raw.filterNot { it.isWhitespace() }.chunked(4).joinToString(" ")

    fun looksValid(raw: String): Boolean {
        val compact = raw.filterNot { it.isWhitespace() }
        return compact.length == LENGTH && compact.all { it in ALPHABET }
    }
}

/** Where the account stands: a key exists on the server (ENABLED), or this device lacks it (INCOMPLETE). */
enum class RecoveryStatus { UNKNOWN, ENABLED, DISABLED, INCOMPLETE }

/**
 * Key backup with a recovery key, the standard Matrix mechanism (as in Element): the phone makes
 * the key, the user keeps it, and a second device (the computer) enters it once to read the
 * encrypted messages sent before it signed in.
 */
class SocialRecovery(private val clientProvider: () -> Client?) {

    private val _status = MutableStateFlow(RecoveryStatus.UNKNOWN)
    val status: StateFlow<RecoveryStatus> = _status.asStateFlow()

    private var handle: TaskHandle? = null

    /** Follows the recovery state of the signed-in client; call again after a new sign-in. */
    @Synchronized
    fun watch() {
        val encryption = clientProvider()?.encryption() ?: return
        handle?.cancel()
        _status.value = encryption.recoveryState().toStatus()
        handle = encryption.recoveryStateListener(
            object : RecoveryStateListener {
                override fun onUpdate(status: RecoveryState) {
                    _status.value = status.toStatus()
                }
            },
        )
    }

    /** Turns on backup and makes the key; the user must write it down, it is not shown again. */
    suspend fun enable(): SocialResult<String> = call("enable") {
        encryption().enableRecovery(
            waitForBackupsToUpload = false,
            passphrase = null,
            progressListener = object : EnableRecoveryProgressListener {
                override fun onUpdate(status: EnableRecoveryProgress) {
                    if (status is EnableRecoveryProgress.RoomKeyUploadError) {
                        logcat(LogPriority.WARN) { "recovery: room key upload error" }
                    }
                }
            },
        ).let { RecoveryKeys.normalize(it) }
    }

    /** A new key in place of a lost one; the old one stops working. */
    suspend fun reset(): SocialResult<String> = call("reset") { RecoveryKeys.normalize(encryption().resetRecoveryKey()) }

    /** Unlocks this device with the key made on the other one. */
    suspend fun recover(key: String): SocialResult<Unit> {
        if (!RecoveryKeys.looksValid(key)) {
            return SocialResult.Failure(SocialError.Unknown("Cette clé n'a pas le bon format : 48 caractères, en groupes de quatre."))
        }
        return call("recover") { encryption().recover(RecoveryKeys.normalize(key)) }
    }

    private fun encryption() = clientProvider()?.encryption() ?: error("not signed in")

    private suspend fun <T> call(what: String, block: suspend () -> T): SocialResult<T> = try {
        SocialResult.Success(block()).also { runCatching { watch() } }
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        logcat(LogPriority.WARN, t) { "recovery $what failed" }
        SocialResult.Failure(SocialError.Unknown(t.message ?: "La récupération a échoué.", t))
    }

    private fun RecoveryState.toStatus() = when (this) {
        RecoveryState.ENABLED -> RecoveryStatus.ENABLED
        RecoveryState.DISABLED -> RecoveryStatus.DISABLED
        RecoveryState.INCOMPLETE -> RecoveryStatus.INCOMPLETE
        RecoveryState.UNKNOWN -> RecoveryStatus.UNKNOWN
    }
}

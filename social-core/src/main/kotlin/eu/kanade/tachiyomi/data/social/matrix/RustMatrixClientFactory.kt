package eu.kanade.tachiyomi.data.social.matrix

import eu.kanade.tachiyomi.data.social.platform.MatrixStoreKeys
import shiro.platform.AppDirectories
import shiro.platform.LogPriority
import shiro.platform.ShiroLog
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.ClientBuilder
import org.matrix.rustcomponents.sdk.ClientSessionDelegate
import org.matrix.rustcomponents.sdk.SlidingSyncVersionBuilder
import org.matrix.rustcomponents.sdk.SqliteStoreBuilder

/**
 * P2-05b: offline Matrix client factory wired against the real Rust SDK API.
 *
 * This is the first production file of the social layer that imports
 * `org.matrix.rustcomponents.sdk.*`. Signatures confirmed against
 * `sdk-android:26.10.23` via reflection probe (P2-05b); see `SdkApiProbeTest`
 * history for the raw output.
 *
 * Runtime behaviour (login, sync, E2EE bootstrap) is not exercised yet: it will
 * be wired in P2-05c against a real homeserver. Until then, [create] is only
 * reachable from tests and must not be invoked from production code.
 */
class RustMatrixClientFactory(
    private val dirs: AppDirectories,
    private val keyProvider: MatrixStoreKeys,
) {

    /**
     * Builds an offline [Client] for [homeserverUrl].
     *
     * Reads the passphrase from [MatrixStoreKeys] (Android Keystore backed on Android),
     * lays out the encrypted store under `filesDir/social/matrix/data` and
     * `cacheDir/social/matrix/cache`, then assembles a [ClientBuilder] with the
     * thread/E2EE flags documented in `P2-01-SDK-SPIKE.md`.
     *
     * @throws MatrixStoreKeyException if the Keystore entry cannot be read.
     */
    suspend fun create(
        homeserverUrl: String,
        sessionDelegate: ClientSessionDelegate? = null,
    ): Client {
        val passphrase = keyProvider.getPassphrase()
        val passphraseText = String(passphrase, Charsets.UTF_8)
        passphrase.fill(0)

        val dataDir = File(dirs.dataDir, STORE_DATA_DIR).apply { mkdirs() }
        val cacheDir = File(dirs.cacheDir, STORE_CACHE_DIR).apply { mkdirs() }

        val storeBuilder = SqliteStoreBuilder(
            dataPath = dataDir.absolutePath,
            cachePath = cacheDir.absolutePath,
        ).passphrase(passphraseText)

        return ClientBuilder()
            .apply { if (sessionDelegate != null) setSessionDelegate(sessionDelegate) }
            .homeserverUrl(homeserverUrl)
            .sqliteStore(storeBuilder)
            .slidingSyncVersionBuilder(SlidingSyncVersionBuilder.NATIVE)
            .threadsEnabled(enabled = true, threadSubscriptions = true)
            .autoEnableCrossSigning(autoEnableCrossSigning = true)
            .autoEnableBackups(autoEnableBackups = true)
            // A friend invited to a room later gets the keys of what was said before (MSC4268), so the
            // home room reads from the start for a new friend. Only rooms with shared history.
            .enableShareHistoryOnInvite(true)
            .build()
    }

    /**
     * Deletes the local Rust SDK SQLite store and its cache. Must only be called
     * after the live client has been closed, otherwise files stay locked.
     */
    suspend fun wipeLocalStore(): Boolean = withContext(Dispatchers.IO) {
        try {
            val dataDir = File(dirs.dataDir, STORE_DATA_DIR)
            val cacheDir = File(dirs.cacheDir, STORE_CACHE_DIR)
            val dataDeleted = !dataDir.exists() || dataDir.deleteRecursively()
            val cacheDeleted = !cacheDir.exists() || cacheDir.deleteRecursively()
            dataDeleted && cacheDeleted
        } catch (t: Throwable) {
            ShiroLog.log("SocialOverlay", LogPriority.ERROR, t) { "wipeLocalStore failed" }
            false
        }
    }

    companion object {
        internal const val STORE_DATA_DIR = "social/matrix/data"
        internal const val STORE_CACHE_DIR = "social/matrix/cache"
    }
}

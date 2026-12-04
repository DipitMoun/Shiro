package eu.kanade.tachiyomi.data.social.platform

/** The passphrase of the local Matrix store, kept by the platform's secure storage. */
fun interface MatrixStoreKeys {
    fun getPassphrase(): ByteArray
}

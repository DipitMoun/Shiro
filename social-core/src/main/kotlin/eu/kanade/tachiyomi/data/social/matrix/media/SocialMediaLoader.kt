package eu.kanade.tachiyomi.data.social.matrix.media

import eu.kanade.tachiyomi.data.social.util.SimpleLruCache
import shiro.platform.AppDirectories
import eu.kanade.tachiyomi.data.social.matrix.ChatMedia
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.matrix.rustcomponents.sdk.MediaSource

/**
 * Downloads the bytes of a chat image through the Matrix client (which also decrypts encrypted
 * attachments) and keeps the latest ones in memory so scrolling does not fetch them again.
 */
class SocialMediaLoader(
    private val sessions: MatrixSessionManager,
    private val dirs: AppDirectories,
) {

    private companion object {
        const val CACHE_BYTES = 32 * 1024 * 1024
    }

    private val cache = SimpleLruCache<String, ByteArray>(CACHE_BYTES) { _, value -> value.size }

    fun cached(media: ChatMedia): ByteArray? = cache.get(media.cacheKey)

    /** Same cache, for a source the SDK already handed over (stories): [key] identifies it. */
    suspend fun loadSource(key: String, source: MediaSource): ByteArray = withContext(Dispatchers.IO) {
        cache.get(key)?.let { return@withContext it }
        val client = sessions.clientOrNull() ?: error("Pas de session Matrix")
        fetch(client, source).also { cache.put(key, it) }
    }

    /**
     * Reads the file without the SDK's own media cache. That cache is keyed by the address of the
     * file, so a copy stored while the attachment was read as a plain file (not decrypted) kept
     * being handed back for the encrypted description of the same file.
     */
    private suspend fun fetch(client: org.matrix.rustcomponents.sdk.Client, source: MediaSource): ByteArray {
        val handle = client.getMediaFile(source, null, "application/octet-stream", false, dirs.cacheDir.path)
        return try {
            java.io.File(handle.path()).readBytes()
        } finally {
            runCatching { handle.close() }
        }
    }

    suspend fun load(media: ChatMedia): ByteArray = withContext(Dispatchers.IO) {
        cache.get(media.cacheKey)?.let { return@withContext it }
        val client = sessions.clientOrNull()
            ?: error("Pas de session Matrix")
        val source = when {
            // The SDK expects {"file": <description>}. The bare description has a "url" key, so it
            // used to be read as a plain address: the encrypted bytes came back undecrypted.
            media.encryptedFileJson != null -> MediaSource.fromJson("""{"file":${media.encryptedFileJson}}""")
            else -> MediaSource.fromUrl(media.url ?: error("Image sans adresse"))
        }
        val bytes = fetch(client, source)
        cache.put(media.cacheKey, bytes)
        bytes
    }
}

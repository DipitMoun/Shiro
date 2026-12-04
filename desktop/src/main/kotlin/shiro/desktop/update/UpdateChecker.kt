package shiro.desktop.update

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

sealed interface UpdateResult {
    data object UpToDate : UpdateResult
    data class Available(val versionName: String, val notes: String, val downloadUrl: String) : UpdateResult
    data class Failed(val reason: String) : UpdateResult
}

class UpdateChecker(
    private val fetchText: suspend (url: String) -> String,
    private val manifestUrl: String,
    private val currentVersionCode: Int,
    private val platform: String?,
    private val releasesPageUrl: String,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun check(): UpdateResult {
        val manifest = try {
            json.decodeFromString<DesktopManifest>(fetchText(manifestUrl))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return UpdateResult.Failed(e.message ?: e.javaClass.simpleName)
        }
        if (manifest.versionCode <= currentVersionCode) return UpdateResult.UpToDate
        val url = platform?.let { manifest.downloads[it] } ?: releasesPageUrl
        return UpdateResult.Available(manifest.versionName, manifest.notes, url)
    }
}

package eu.kanade.tachiyomi.extension.anime

import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.flow.Flow

/**
 * The anime extensions of the app the shared screens run in: Android's extension manager
 * (APKs installed through the system), or the PC extension host (APKs converted and loaded
 * in memory).
 */
interface AnimeExtensionPlatform {

    val installed: Flow<List<AnimeExtension.Installed>>
    val untrusted: Flow<List<AnimeExtension.Untrusted>>
    val available: Flow<List<AnimeExtension.Available>>

    /** Whether installing needs a system permission (Android installers); emits at least once. */
    val installNeedsPermission: Flow<Boolean>

    fun install(extension: AnimeExtension.Available): Flow<InstallStep>

    fun update(extension: AnimeExtension.Installed): Flow<InstallStep>

    fun cancel(extension: AnimeExtension)

    fun uninstall(extension: AnimeExtension)

    /** Fetches the extension lists of the repositories. */
    suspend fun findAvailable()

    suspend fun trust(extension: AnimeExtension.Untrusted)

    /** Drops the cookies of these sites; returns how many went. */
    fun clearCookies(urls: List<String>): Int
}

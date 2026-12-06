package eu.kanade.tachiyomi.extension.anime

import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.flow.Flow
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrl
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** The extensions installed through Android, as the extension manager keeps them. */
class AndroidAnimeExtensionPlatform(
    private val manager: AnimeExtensionManager = Injekt.get(),
    private val basePreferences: BasePreferences = Injekt.get(),
    private val network: NetworkHelper = Injekt.get(),
) : AnimeExtensionPlatform {

    override val installed: Flow<List<AnimeExtension.Installed>> get() = manager.installedExtensionsFlow
    override val untrusted: Flow<List<AnimeExtension.Untrusted>> get() = manager.untrustedExtensionsFlow
    override val available: Flow<List<AnimeExtension.Available>> get() = manager.availableExtensionsFlow

    override val installNeedsPermission: Flow<Boolean>
        get() = basePreferences.extensionInstaller().changes().map { it.requiresSystemPermission }

    override fun install(extension: AnimeExtension.Available): Flow<InstallStep> = manager.installExtension(extension)

    override fun update(extension: AnimeExtension.Installed): Flow<InstallStep> = manager.updateExtension(extension)

    override fun cancel(extension: AnimeExtension) = manager.cancelInstallUpdateExtension(extension)

    override fun uninstall(extension: AnimeExtension) = manager.uninstallExtension(extension)

    override suspend fun findAvailable() = manager.findAvailableExtensions()

    override suspend fun trust(extension: AnimeExtension.Untrusted) = manager.trust(extension)

    override fun clearCookies(urls: List<String>): Int = urls.sumOf {
        runCatching { network.cookieJar.remove(it.toHttpUrl()) }.getOrDefault(0)
    }
}

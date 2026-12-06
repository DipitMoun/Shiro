package shiro.desktop.shared

import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionPlatform
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mihon.domain.extension.anime.model.AnimeExtensionStore
import shiro.extensions.AvailableExtension
import shiro.extensions.ExtensionHost
import shiro.extensions.InstalledExtension
import shiro.extensions.LoadResult

/**
 * The PC extensions: APKs from the repositories, converted and loaded in memory by the
 * extension host. No system installer, so no permission and no signature to trust.
 */
class DesktopAnimeExtensionPlatform(private val host: ExtensionHost) : AnimeExtensionPlatform {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val offered = MutableStateFlow<List<AvailableExtension>>(emptyList())

    override val installed: Flow<List<AnimeExtension.Installed>> =
        combine(host.installed, offered) { installed, offered ->
            val newest = offered.associateBy { it.pkgName }
            installed.map { it.toInstalled(newest[it.pkgName]) }
        }

    override val untrusted: Flow<List<AnimeExtension.Untrusted>> = flowOf(emptyList())

    override val available: Flow<List<AnimeExtension.Available>> = offered.map { list -> list.map { it.toAvailable() } }

    override val installNeedsPermission: Flow<Boolean> = flowOf(false)

    override fun install(extension: AnimeExtension.Available): Flow<InstallStep> =
        installFrom(offered.value.firstOrNull { it.apkUrl == extension.apkUrl })

    override fun update(extension: AnimeExtension.Installed): Flow<InstallStep> =
        installFrom(offered.value.firstOrNull { it.pkgName == extension.pkgName })

    private fun installFrom(extension: AvailableExtension?): Flow<InstallStep> = flow {
        if (extension == null) {
            emit(InstallStep.Error)
            return@flow
        }
        emit(InstallStep.Downloading)
        val result = runCatching { host.install(extension) }.getOrNull()
        emit(if (result is LoadResult.Success) InstallStep.Installed else InstallStep.Error)
    }

    // Downloads are short and not queued: nothing to cancel.
    override fun cancel(extension: AnimeExtension) = Unit

    override fun uninstall(extension: AnimeExtension) {
        scope.launch { host.uninstall(extension.pkgName) }
    }

    override suspend fun findAvailable() {
        offered.value = host.available().first
    }

    override suspend fun trust(extension: AnimeExtension.Untrusted) = Unit

    private fun InstalledExtension.toInstalled(newest: AvailableExtension?) = AnimeExtension.Installed(
        name = name,
        pkgName = pkgName,
        versionName = versionName,
        versionCode = versionCode,
        libVersion = libVersion,
        lang = lang,
        isNsfw = isNsfw,
        isTorrent = false,
        pkgFactory = null,
        sources = sources,
        icon = null,
        hasUpdate = newest != null && newest.versionCode > versionCode,
        isShared = false,
    )

    private fun AvailableExtension.toAvailable() = AnimeExtension.Available(
        name = name,
        pkgName = pkgName,
        versionName = versionName,
        versionCode = versionCode,
        libVersion = libVersion ?: 0.0,
        lang = lang,
        isNsfw = isNsfw,
        isTorrent = false,
        sources = sources.map { AnimeExtension.Available.AnimeSource(it.id, it.lang, it.name, it.baseUrl) },
        apkUrl = apkUrl,
        iconUrl = iconUrl,
        store = storeOf(repoUrl),
    )

    private fun storeOf(repoUrl: String) = AnimeExtensionStore(
        indexUrl = repoUrl,
        name = repoUrl.removePrefix("https://").removePrefix("http://").substringBefore('/'),
        badgeLabel = "",
        signingKey = "",
        contact = AnimeExtensionStore.Contact(website = repoUrl, discord = null),
        isLegacy = true,
        extensionListUrl = null,
    )
}

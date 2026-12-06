package shiro.desktop.shared

import eu.kanade.domain.extension.anime.interactor.GetAnimeExtensionSources
import eu.kanade.domain.source.anime.interactor.ToggleAnimeIncognito
import eu.kanade.domain.source.anime.interactor.ToggleAnimeSource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionPlatform
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeExtensionDetailsScreenModel
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.common.preference.FilePreferenceStore
import java.io.File
import java.lang.reflect.Proxy

/** The shared extension page lists the extension's sources and switches them on and off. */
class AnimeExtensionDetailsScreenModelTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `sources are listed and a disabled one drops to the bottom`() = runBlocking<Unit> {
        val preferences = SourcePreferences(FilePreferenceStore(File(dir, "prefs.properties")))
        val extension = AnimeExtension.Installed(
            name = "Ext", pkgName = "pkg.ext", versionName = "1", versionCode = 1, libVersion = 16.0, lang = "fr",
            isNsfw = false, isTorrent = false, pkgFactory = null,
            sources = listOf(source(1L, "Alpha"), source(2L, "Beta")),
            icon = null, hasUpdate = false, isShared = false,
        )
        val model = AnimeExtensionDetailsScreenModel(
            pkgName = "pkg.ext",
            extensionManager = SinglePlatform(extension),
            getExtensionSources = GetAnimeExtensionSources(preferences),
            toggleSource = ToggleAnimeSource(preferences),
            toggleIncognito = ToggleAnimeIncognito(preferences),
            preferences = preferences,
        )
        try {
            val loaded = withTimeout(10_000) { model.state.first { !it.isLoading && it.sources.size == 2 } }
            loaded.sources.map { it.source.name to it.enabled } shouldBe listOf("Alpha" to true, "Beta" to true)

            model.toggleSource(1L)
            val toggled = withTimeout(10_000) { model.state.first { s -> s.sources.any { !it.enabled } } }
            toggled.sources.map { it.source.name to it.enabled } shouldBe listOf("Beta" to true, "Alpha" to false)

            model.toggleIncognito(true)
            preferences.incognitoAnimeExtensions().get() shouldBe setOf("pkg.ext")
            withTimeout(10_000) { model.state.first { it.isIncognito } }.isIncognito shouldBe true
        } finally {
            model.dispose()
        }
    }

    private fun source(id: Long, name: String): AnimeSource =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AnimeSource::class.java)) { proxy, method, args ->
            when (method.name) {
                "getId" -> id
                "getName" -> name
                "getLang" -> "fr"
                "toString" -> name
                "hashCode" -> id.toInt()
                "equals" -> proxy === args?.get(0)
                else -> throw UnsupportedOperationException(method.name)
            }
        } as AnimeSource

    private class SinglePlatform(extension: AnimeExtension.Installed) : AnimeExtensionPlatform {
        override val installed: Flow<List<AnimeExtension.Installed>> = MutableStateFlow(listOf(extension))
        override val untrusted: Flow<List<AnimeExtension.Untrusted>> = flowOf(emptyList())
        override val available: Flow<List<AnimeExtension.Available>> = flowOf(emptyList())
        override val installNeedsPermission: Flow<Boolean> = flowOf(false)
        override fun install(extension: AnimeExtension.Available): Flow<InstallStep> = flowOf(InstallStep.Installed)
        override fun update(extension: AnimeExtension.Installed): Flow<InstallStep> = flowOf(InstallStep.Installed)
        override fun cancel(extension: AnimeExtension) = Unit
        override fun uninstall(extension: AnimeExtension) = Unit
        override suspend fun findAvailable() = Unit
        override suspend fun trust(extension: AnimeExtension.Untrusted) = Unit
        override fun clearCookies(urls: List<String>) = 0
    }
}

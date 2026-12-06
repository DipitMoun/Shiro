package shiro.desktop.shared

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionPlatform
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionUiModel
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsScreenModel
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mihon.domain.extension.anime.model.AnimeExtensionStore
import org.junit.jupiter.api.Test
import tachiyomi.i18n.MR
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.common.preference.FilePreferenceStore
import java.io.File

/** The shared extensions screen model sorts what the platform gives into the phone's sections. */
class AnimeExtensionsScreenModelTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `updates, installed and available extensions land in their sections`() = runBlocking<Unit> {
        val platform = FakePlatform(
            installed = listOf(installed("Old", hasUpdate = true), installed("Fresh", hasUpdate = false)),
            available = listOf(available("NewOne", lang = "en")),
        )
        val model = AnimeExtensionsScreenModel(
            preferences = SourcePreferences(FilePreferenceStore(File(dir, "prefs.properties"))),
            extensionManager = platform,
        )
        try {
            val state = withTimeout(10_000) { model.state.first { !it.isLoading && it.items.size == 3 } }
            state.items.map { (header, items) -> header.label() to items.map { it.extension.name } } shouldBe listOf(
                "updates" to listOf("Old"),
                "installed" to listOf("Fresh"),
                "English" to listOf("NewOne"),
            )
            platform.searched shouldBe true
        } finally {
            model.dispose()
        }
    }

    private fun AnimeExtensionUiModel.Header.label() = when (this) {
        is AnimeExtensionUiModel.Header.Resource -> if (textRes == MR.strings.ext_updates_pending) "updates" else "installed"
        is AnimeExtensionUiModel.Header.Text -> text
    }

    private fun installed(name: String, hasUpdate: Boolean) = AnimeExtension.Installed(
        name = name, pkgName = "pkg.$name", versionName = "1", versionCode = 1, libVersion = 16.0, lang = "en",
        isNsfw = false, isTorrent = false, pkgFactory = null, sources = emptyList(), icon = null,
        hasUpdate = hasUpdate, isShared = false,
    )

    private fun available(name: String, lang: String) = AnimeExtension.Available(
        name = name, pkgName = "pkg.$name", versionName = "1", versionCode = 1, libVersion = 16.0, lang = lang,
        isNsfw = false, isTorrent = false,
        sources = listOf(AnimeExtension.Available.AnimeSource(id = 1L, lang = lang, name = name, baseUrl = "https://x")),
        apkUrl = "https://x/$name.apk", iconUrl = "",
        store = AnimeExtensionStore("https://x", "x", "", "", AnimeExtensionStore.Contact("https://x", null), true, null),
    )

    private class FakePlatform(
        installed: List<AnimeExtension.Installed>,
        available: List<AnimeExtension.Available>,
    ) : AnimeExtensionPlatform {
        var searched = false
        override val installed: Flow<List<AnimeExtension.Installed>> = MutableStateFlow(installed)
        override val untrusted: Flow<List<AnimeExtension.Untrusted>> = flowOf(emptyList())
        override val available: Flow<List<AnimeExtension.Available>> = MutableStateFlow(available)
        override val installNeedsPermission: Flow<Boolean> = flowOf(false)
        override fun install(extension: AnimeExtension.Available): Flow<InstallStep> = flowOf(InstallStep.Installed)
        override fun update(extension: AnimeExtension.Installed): Flow<InstallStep> = flowOf(InstallStep.Installed)
        override fun cancel(extension: AnimeExtension) = Unit
        override fun uninstall(extension: AnimeExtension) = Unit
        override suspend fun findAvailable() { searched = true }
        override suspend fun trust(extension: AnimeExtension.Untrusted) = Unit
        override fun clearCookies(urls: List<String>) = 0
    }
}

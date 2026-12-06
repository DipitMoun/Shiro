package shiro.desktop.shared

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeSource
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import shiro.extensions.ExtensionHost
import tachiyomi.domain.source.anime.model.StubAnimeSource
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.model.StubMangaSource
import tachiyomi.domain.source.manga.service.MangaSourceManager
import java.util.concurrent.ConcurrentHashMap

/** Anime sources of the extensions installed on the PC; unknown ids get a stub, as on Android. */
class DesktopAnimeSourceManager(private val host: ExtensionHost) : AnimeSourceManager {
    private val stubs = ConcurrentHashMap<Long, StubAnimeSource>()

    override val isInitialized: StateFlow<Boolean> = MutableStateFlow(true)
    override val sources: Flow<List<AnimeSource>> = host.installed.map { host.sources }

    // The multi-source work adapter is built in, as on Android: a catalog work opens through it.
    override fun get(sourceKey: Long): AnimeSource? =
        if (sourceKey == MultiSourceAnimeSource.ID) MultiSourceAnimeSource else host.source(sourceKey)

    override fun getOrStub(sourceKey: Long): AnimeSource =
        get(sourceKey) ?: stubs.getOrPut(sourceKey) { StubAnimeSource(id = sourceKey, lang = "", name = "") }

    override fun getAll(): List<AnimeSource> = host.sources

    override fun getOnlineSources(): List<AnimeHttpSource> = host.sources.filterIsInstance<AnimeHttpSource>()

    override fun getStubSources(): List<StubAnimeSource> = stubs.values.toList()
}

/** The PC has no manga extensions yet: every manga source is a stub. */
class DesktopMangaSourceManager : MangaSourceManager {
    private val stubs = ConcurrentHashMap<Long, StubMangaSource>()

    override val isInitialized: StateFlow<Boolean> = MutableStateFlow(true)
    override val catalogueSources: Flow<List<CatalogueSource>> = flowOf(emptyList())

    override fun get(sourceKey: Long): MangaSource? = null

    override fun getOrStub(sourceKey: Long): MangaSource =
        stubs.getOrPut(sourceKey) { StubMangaSource(id = sourceKey, lang = "", name = "") }

    override fun getOnlineSources(): List<HttpSource> = emptyList()

    override fun getCatalogueSources(): List<CatalogueSource> = emptyList()

    override fun getStubSources(): List<StubMangaSource> = stubs.values.toList()
}

package eu.kanade.tachiyomi.data.multisource

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate
import eu.kanade.tachiyomi.animesource.model.SAnimeSeasonUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.AnimeRelation
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.browse.catalog.CatalogExtraSources
import eu.kanade.tachiyomi.ui.browse.catalog.CatalogSourceResolver
import eu.kanade.tachiyomi.ui.browse.catalog.CatalogWork
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.common.preference.FilePreferenceStore
import tachiyomi.domain.source.anime.model.StubAnimeSource
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import java.io.File

class MultiSourceAnimeMapperTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `every episode goes to the source that lists the work`() = runBlocking<Unit> {
        val source = FakeSource(id = 42L, title = "Frieren", episodes = 3)
        val workStore = MultiSourceWorkStore(FilePreferenceStore(File(dir, "works.properties")))
        val mappingStore = MultiSourceMappingStore(FilePreferenceStore(File(dir, "mappings.properties")))
        val resolver = CatalogSourceResolver(
            sourceManager = FakeSourceManager(listOf(source)),
            sourcePreferences = SourcePreferences(FilePreferenceStore(File(dir, "prefs.properties"))),
            extraSources = CatalogExtraSources.None,
        )
        val url = workStore.put(CatalogWork(id = "anilist:154587", title = "Frieren", episodes = 3))

        val result = MultiSourceAnimeMapper(workStore, mappingStore, resolver).map(url, installedSourceIds = emptySet())

        result.error shouldBe null
        result.report!!.complete shouldBe true
        mappingStore.get(url).mapValues { it.value.sourceId } shouldBe mapOf(1 to 42L, 2 to 42L, 3 to 42L)
        MultiSourceAnimeMapper(workStore, mappingStore, resolver).cached(url)?.assignedEpisodes shouldBe 3
    }

    @Test
    fun `no source means no mapping and a reason`() = runBlocking<Unit> {
        val workStore = MultiSourceWorkStore(FilePreferenceStore(File(dir, "works.properties")))
        val mappingStore = MultiSourceMappingStore(FilePreferenceStore(File(dir, "mappings.properties")))
        val resolver = CatalogSourceResolver(
            sourceManager = FakeSourceManager(emptyList()),
            sourcePreferences = SourcePreferences(FilePreferenceStore(File(dir, "prefs.properties"))),
            extraSources = CatalogExtraSources.None,
        )
        val url = workStore.put(CatalogWork(id = "anilist:1", title = "Frieren", episodes = 3))

        val result = MultiSourceAnimeMapper(workStore, mappingStore, resolver).map(url, installedSourceIds = emptySet())

        (result.report?.assignedEpisodes ?: 0) shouldBe 0
        (result.error != null) shouldBe true
    }

    private class FakeSource(override val id: Long, private val title: String, private val episodes: Int) : AnimeSource {
        override val name = "Fake"
        override val lang = "en"
        override val supportsLatest = false
        override val supportsRelatedAnime = false
        override suspend fun getPopularAnime(page: Int) = AnimesPage(emptyList(), false)
        override suspend fun getLatestUpdates(page: Int) = AnimesPage(emptyList(), false)
        override suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList) =
            AnimesPage(listOf(SAnime.create().also { it.url = "/a"; it.title = title }), false)
        override suspend fun getAnimeEpisodeUpdate(
            anime: SAnime,
            episodes: List<SEpisode>,
            fetchDetails: Boolean,
            fetchEpisodes: Boolean,
        ) = SAnimeEpisodeUpdate(
            anime,
            (1..this.episodes).map { n ->
                SEpisode.create().also { it.url = "/a/$n"; it.name = "Episode $n"; it.episode_number = n.toFloat() }
            },
        )
        override suspend fun getAnimeSeasonUpdate(
            anime: SAnime,
            seasons: List<SAnime>,
            fetchDetails: Boolean,
            fetchSeasons: Boolean,
        ) = SAnimeSeasonUpdate(anime, emptyList())
        override suspend fun getRelatedAnimeList(anime: SAnime) = emptyList<AnimeRelation>()
    }

    private class FakeSourceManager(private val list: List<AnimeSource>) : AnimeSourceManager {
        override val isInitialized = MutableStateFlow(true)
        override val sources = flowOf(list)
        override fun get(sourceKey: Long) = list.firstOrNull { it.id == sourceKey }
        override fun getOrStub(sourceKey: Long) = get(sourceKey) ?: StubAnimeSource(id = sourceKey, lang = "", name = "")
        override fun getAll() = list
        override fun getOnlineSources() = list.filterIsInstance<AnimeHttpSource>()
        override fun getStubSources() = emptyList<StubAnimeSource>()
    }
}

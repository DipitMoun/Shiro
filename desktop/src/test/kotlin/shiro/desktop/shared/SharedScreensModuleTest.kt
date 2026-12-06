package shiro.desktop.shared

import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimeRelation
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate
import eu.kanade.tachiyomi.animesource.model.SAnimeSeasonUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreenModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import tachiyomi.data.source.anime.AnimeSourceRepositoryImpl
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.anime.interactor.GetRemoteAnime
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.data.multisource.MultiSourceAnimeSource
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkOpener
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkStore
import eu.kanade.tachiyomi.ui.browse.anime.source.discover.AnimeDiscoverScreenModel
import eu.kanade.tachiyomi.ui.browse.catalog.CatalogWork
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreenModel
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryScreenModel
import io.kotest.matchers.shouldBe
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoreScreenState
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoresScreenModel
import tachiyomi.core.common.preference.TriState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import shiro.desktop.anime.Covers
import shiro.extensions.ExtensionHost
import tachiyomi.data.DesktopAnimeDatabase
import tachiyomi.data.DesktopMangaDatabase
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/**
 * The shared library screen logic runs on the PC wiring: same repositories, PC files.
 * Injekt is global, so the module is installed once for the class, as the app does at start.
 */
class SharedScreensModuleTest {

    @Test
    fun `the shared anime library model lists a work added to the PC library`() = runBlocking<Unit> {
        val repository = Injekt.get<AnimeRepository>()
        val id = repository.insertAnime(Anime.create().copy(source = 7L, url = "/frieren", title = "Frieren"))!!
        repository.updateAnime(AnimeUpdate(id = id, favorite = true))

        val model = AnimeLibraryScreenModel()
        try {
            val loaded = withTimeout(10_000) { model.state.first { !it.isLoading } }
            loaded.library.values.flatten().map { it.libraryAnime.anime.title }.distinct() shouldBe listOf("Frieren")
        } finally {
            model.dispose()
        }
    }

    @Test
    fun `the shared manga library model lists a manga added to the PC library`() = runBlocking<Unit> {
        val repository = Injekt.get<MangaRepository>()
        val id = repository.insertManga(Manga.create().copy(source = 7L, url = "/berserk", title = "Berserk"))!!
        repository.updateManga(MangaUpdate(id = id, favorite = true))

        val model = MangaLibraryScreenModel()
        try {
            val loaded = withTimeout(10_000) { model.state.first { !it.isLoading } }
            loaded.library.values.flatten().map { it.libraryManga.manga.title }.distinct() shouldBe listOf("Berserk")
        } finally {
            model.dispose()
        }
    }

    @Test
    fun `a catalog work opens as a multi-source anime with its details kept`() = runBlocking<Unit> {
        val work = CatalogWork(id = "anilist:154587", title = "Frieren", episodes = 28, synopsis = "Apres la quete")

        val animeId = Injekt.get<MultiSourceWorkOpener>().open(work)

        val anime = Injekt.get<AnimeRepository>().getAnimeById(animeId)
        anime.source shouldBe MultiSourceAnimeSource.ID
        anime.title shouldBe "Frieren"
        Injekt.get<MultiSourceWorkStore>().get(anime.url)?.episodes shouldBe 28
        Injekt.get<AnimeSourceManager>().get(anime.source) shouldBe MultiSourceAnimeSource
    }

    @Test
    fun `opening a work from Explorer gives a multi-source anime the PC can open`() = runBlocking<Unit> {
        val model = AnimeDiscoverScreenModel()
        try {
            model.open(CatalogWork(id = "anilist:21", title = "One Piece"))
            val animeId = withTimeout(10_000) { model.state.first { it.openAnimeId != null } }.openAnimeId!!
            val anime = Injekt.get<AnimeRepository>().getAnimeById(animeId)
            Injekt.get<AnimeSourceManager>().get(anime.source) shouldBe MultiSourceAnimeSource
        } finally {
            model.dispose()
        }
    }

    @Test
    fun `the shared work page model loads a work and its episodes from the PC database`() = runBlocking<Unit> {
        val animeId = Injekt.get<AnimeRepository>().insertAnime(
            Anime.create().copy(source = 7L, url = "/mushishi", title = "Mushishi", initialized = true),
        )!!
        Injekt.get<EpisodeRepository>().addAllEpisodes(
            listOf(1.0, 2.0).map { n ->
                Episode.create().copy(animeId = animeId, url = "/mushishi/$n", name = "Episode $n", episodeNumber = n)
            },
        )

        val model = AnimeScreenModel(animeId, isFromSource = false)
        try {
            val loaded = withTimeout(10_000) {
                model.state.first { it is AnimeScreenModel.State.Success && it.episodes.size == 2 }
            } as AnimeScreenModel.State.Success
            loaded.anime.title shouldBe "Mushishi"
            loaded.processedEpisodes.map { it.episode.name }.toSet() shouldBe setOf("Episode 1.0", "Episode 2.0")
        } finally {
            model.dispose()
        }
    }

    @Test
    fun `the episode settings of the work page filter out the seen episodes`() = runBlocking<Unit> {
        val animeId = Injekt.get<AnimeRepository>().insertAnime(
            Anime.create().copy(source = 7L, url = "/kino", title = "Kino", initialized = true),
        )!!
        Injekt.get<EpisodeRepository>().addAllEpisodes(
            listOf(1.0, 2.0).map { n ->
                Episode.create().copy(animeId = animeId, url = "/kino/$n", name = "Episode $n", episodeNumber = n, seen = n == 1.0)
            },
        )

        val model = AnimeScreenModel(animeId, isFromSource = false)
        try {
            withTimeout(10_000) { model.state.first { it is AnimeScreenModel.State.Success && it.episodes.size == 2 } }
            model.showSettingsDialog()
            (model.state.value as AnimeScreenModel.State.Success).dialog shouldBe AnimeScreenModel.Dialog.EpisodeSettingsSheet

            model.setUnseenFilter(TriState.ENABLED_IS)

            val filtered = withTimeout(10_000) {
                model.state.first { (it as? AnimeScreenModel.State.Success)?.processedEpisodes?.count() == 1 }
            } as AnimeScreenModel.State.Success
            filtered.processedEpisodes.map { it.episode.name }.toList() shouldBe listOf("Episode 2.0")
        } finally {
            model.dispose()
        }
    }

    @Test
    fun `the shared repositories page adds and removes a PC repository`() = runBlocking<Unit> {
        val model = AnimeExtensionStoresScreenModel()
        try {
            model.createRepo("https://example.org/repo/index.min.json")
            val added = withTimeout(10_000) {
                model.state.first { (it as? AnimeExtensionStoreScreenState.Success)?.stores?.isNotEmpty() == true }
            } as AnimeExtensionStoreScreenState.Success
            added.stores.map { it.indexUrl } shouldBe listOf("https://example.org/repo")

            model.deleteRepo("https://example.org/repo")
            withTimeout(10_000) {
                model.state.first { (it as? AnimeExtensionStoreScreenState.Success)?.stores?.isEmpty() == true }
            }
        } finally {
            model.dispose()
        }
    }

    @Test
    fun `browsing a source pages its popular works and a long press adds one to the library`() = runBlocking<Unit> {
        val source = TwoWorksSource()
        val base = Injekt.get<AnimeSourceManager>()
        val manager = object : AnimeSourceManager by base {
            override fun get(sourceKey: Long) = if (sourceKey == source.id) source else base.get(sourceKey)
            override fun getOrStub(sourceKey: Long) = if (sourceKey == source.id) source else base.getOrStub(sourceKey)
        }
        Injekt.get<LibraryPreferences>().defaultAnimeCategory().set(0)
        val model = BrowseAnimeSourceScreenModel(
            sourceId = source.id,
            listingQuery = GetRemoteAnime.QUERY_POPULAR,
            sourceManager = manager,
            getRemoteAnime = GetRemoteAnime(AnimeSourceRepositoryImpl(manager, anime.handler)),
        )
        val presenter = object : PagingDataPresenter<StateFlow<Anime>>(Dispatchers.Main, null) {
            override suspend fun presentPagingDataEvent(event: PagingDataEvent<StateFlow<Anime>>) = Unit
        }
        val collecting = launch(Dispatchers.Main) {
            model.animePagerFlowFlow.collectLatest { pager -> pager.collectLatest { presenter.collectFrom(it) } }
        }
        try {
            withTimeout(10_000) { while (presenter.size < 2) delay(50) }
            val works = presenter.snapshot().items.map { it.value }
            works.map { it.title } shouldBe listOf("Alpha", "Beta")

            model.addFavorite(works.first())
            val repository = Injekt.get<AnimeRepository>()
            withTimeout(10_000) { while (!repository.getAnimeById(works.first().id).favorite) delay(50) }
            repository.getAnimeById(works.last().id).favorite shouldBe false
        } finally {
            collecting.cancel()
            model.dispose()
        }
    }

    private class TwoWorksSource : eu.kanade.tachiyomi.animesource.AnimeSource {
        override val id = 4242L
        override val name = "Deux oeuvres"
        override val supportsLatest = false
        override suspend fun getPopularAnime(page: Int) = AnimesPage(
            listOf("Alpha", "Beta").map { title -> SAnime.create().apply { url = "/$title"; this.title = title } },
            hasNextPage = false,
        )
        override suspend fun getLatestUpdates(page: Int): AnimesPage = error("not used")
        override suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList): AnimesPage =
            error("not used")
        override suspend fun getAnimeEpisodeUpdate(
            anime: SAnime,
            episodes: List<SEpisode>,
            fetchDetails: Boolean,
            fetchEpisodes: Boolean,
        ): SAnimeEpisodeUpdate = error("not used")
        override suspend fun getAnimeSeasonUpdate(
            anime: SAnime,
            seasons: List<SAnime>,
            fetchDetails: Boolean,
            fetchSeasons: Boolean,
        ): SAnimeSeasonUpdate = error("not used")
        override suspend fun getRelatedAnimeList(anime: SAnime): List<AnimeRelation> = emptyList()
    }

    companion object {
        @TempDir
        @JvmStatic
        lateinit var dir: File

        private lateinit var anime: DesktopAnimeDatabase
        private lateinit var manga: DesktopMangaDatabase

        @BeforeAll
        @JvmStatic
        fun install() {
            anime = DesktopAnimeDatabase.inMemory()
            manga = DesktopMangaDatabase.inMemory()
            val extensions = ExtensionHost(File(dir, "extensions"), File(dir, "cache"))
            SharedScreensModule.install(dir, anime, manga, extensions, Covers(File(dir, "covers"), OkHttpClient()))
        }

        @AfterAll
        @JvmStatic
        fun close() {
            anime.close()
            manga.close()
        }
    }
}

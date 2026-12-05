package shiro.desktop.shared

import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryScreenModel
import io.kotest.matchers.shouldBe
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
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.entries.manga.repository.MangaRepository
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

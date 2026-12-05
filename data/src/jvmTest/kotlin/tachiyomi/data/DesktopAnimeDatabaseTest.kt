package tachiyomi.data

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.data.entries.anime.AnimeRepositoryImpl
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import java.io.File

/** The Android repositories, unchanged, on the desktop JDBC driver. */
class DesktopAnimeDatabaseTest {

    private fun anime(url: String, title: String) = Anime.create().copy(source = 42L, url = url, title = title)

    @Test
    fun `an anime added to the library comes back from the library query`() = runBlocking<Unit> {
        DesktopAnimeDatabase.inMemory().use { database ->
            val repository = AnimeRepositoryImpl(database.handler)
            val id = repository.insertAnime(anime("/a", "Frieren"))!!
            repository.insertAnime(anime("/b", "Not in library"))

            repository.updateAnime(AnimeUpdate(id = id, favorite = true))

            repository.getAnimeFavorites().map { it.title } shouldContainExactly listOf("Frieren")
            repository.getAnimeByUrlAndSourceId("/a", 42L)!!.favorite shouldBe true
        }
    }

    @Test
    fun `a file database keeps its data after reopening and is released on close`(@TempDir dir: File) = runBlocking<Unit> {
        val file = File(dir, "anime/library.db")
        DesktopAnimeDatabase.open(file).use { database ->
            val repository = AnimeRepositoryImpl(database.handler)
            val id = repository.insertAnime(anime("/a", "Frieren"))!!
            repository.updateAnime(AnimeUpdate(id = id, favorite = true))
        }
        DesktopAnimeDatabase.open(file).use { database ->
            AnimeRepositoryImpl(database.handler).getAnimeFavorites().map { it.title } shouldContainExactly listOf("Frieren")
        }
        file.delete() shouldBe true
    }
}

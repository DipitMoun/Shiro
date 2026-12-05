package tachiyomi.data

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.data.entries.manga.MangaRepositoryImpl
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import java.io.File

/** The Android manga repositories, unchanged, on the desktop JDBC driver. */
class DesktopMangaDatabaseTest {

    private fun manga(url: String, title: String) = Manga.create().copy(source = 42L, url = url, title = title)

    @Test
    fun `a manga added to the library comes back from the library query`() = runBlocking<Unit> {
        DesktopMangaDatabase.inMemory().use { database ->
            val repository = MangaRepositoryImpl(database.handler)
            val id = repository.insertManga(manga("/a", "Berserk"))!!
            repository.insertManga(manga("/b", "Not in library"))

            repository.updateManga(MangaUpdate(id = id, favorite = true))

            repository.getMangaFavorites().map { it.title } shouldContainExactly listOf("Berserk")
        }
    }

    @Test
    fun `a file database keeps its data after reopening`(@TempDir dir: File) = runBlocking<Unit> {
        val file = File(dir, "manga/library.db")
        DesktopMangaDatabase.open(file).use { database ->
            val repository = MangaRepositoryImpl(database.handler)
            val id = repository.insertManga(manga("/a", "Berserk"))!!
            repository.updateManga(MangaUpdate(id = id, favorite = true))
        }
        DesktopMangaDatabase.open(file).use { database ->
            MangaRepositoryImpl(database.handler).getMangaFavorites().map { it.title } shouldContainExactly listOf("Berserk")
        }
        file.delete() shouldBe true
    }
}

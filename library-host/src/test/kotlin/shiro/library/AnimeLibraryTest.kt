package shiro.library

import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AnimeLibraryTest {

    private val library = AnimeLibrary.inMemory()

    @AfterEach
    fun close() = library.close()

    private fun anime(url: String, title: String) = SAnime.create().apply {
        this.url = url
        this.title = title
        thumbnail_url = "https://img/$url.jpg"
        genre = "Action, Drame"
        status = SAnime.ONGOING
    }

    private fun episode(url: String, number: Float, name: String = "Episode $number") = SEpisode.create().apply {
        this.url = url
        this.name = name
        episode_number = number
        date_upload = 1000L * number.toLong()
    }

    @Test
    fun `added anime shows in the library with its metadata`() = runTest {
        library.addToLibrary(7L, anime("/a", "Frieren"))

        val items = library.observeLibrary().first()
        items.map { it.title } shouldContainExactly listOf("Frieren")
        items[0].source shouldBe 7L
        items[0].url shouldBe "/a"
        items[0].thumbnailUrl shouldBe "https://img//a.jpg"
        items[0].category shouldBe 0L
    }

    @Test
    fun `an anime only opened is stored but not in the library`() = runTest {
        val id = library.upsertAnime(7L, anime("/a", "Frieren"))

        library.find(7L, "/a")?.id shouldBe id
        library.find(7L, "/a")?.favorite shouldBe false
        library.observeLibrary().first().shouldBeEmpty()
    }

    @Test
    fun `adding twice keeps a single row and refreshes the title`() = runTest {
        val first = library.addToLibrary(7L, anime("/a", "Frieren"))
        val second = library.addToLibrary(7L, anime("/a", "Frieren: Beyond"))

        second shouldBe first
        library.observeLibrary().first().map { it.title } shouldContainExactly listOf("Frieren: Beyond")
    }

    @Test
    fun `removed anime leaves the library but keeps its episodes`() = runTest {
        val id = library.addToLibrary(7L, anime("/a", "Frieren"))
        library.syncEpisodes(id, listOf(episode("/e1", 1f)))

        library.removeFromLibrary(id)

        library.observeLibrary().first().shouldBeEmpty()
        library.find(7L, "/a")?.favorite shouldBe false
        library.observeEpisodes(id).first().map { it.url } shouldContainExactly listOf("/e1")
    }

    @Test
    fun `episode sync keeps seen state, adds new episodes and drops removed ones`() = runTest {
        val id = library.addToLibrary(7L, anime("/a", "Frieren"))
        library.syncEpisodes(id, listOf(episode("/e2", 2f), episode("/e1", 1f)))
        val e1 = library.observeEpisodes(id).first().single { it.url == "/e1" }
        library.setSeen(listOf(e1.id), true)

        library.syncEpisodes(id, listOf(episode("/e3", 3f), episode("/e1", 1f, "Le départ")))

        val episodes = library.observeEpisodes(id).first()
        episodes.map { it.url } shouldContainExactly listOf("/e3", "/e1")
        episodes.single { it.url == "/e1" }.seen shouldBe true
        episodes.single { it.url == "/e1" }.name shouldBe "Le départ"
        episodes.single { it.url == "/e3" }.seen shouldBe false
    }

    @Test
    fun `library counts unseen episodes`() = runTest {
        val id = library.addToLibrary(7L, anime("/a", "Frieren"))
        library.syncEpisodes(id, listOf(episode("/e3", 3f), episode("/e2", 2f), episode("/e1", 1f)))
        val e1 = library.observeEpisodes(id).first().single { it.url == "/e1" }
        library.setSeen(listOf(e1.id), true)

        val item = library.observeLibrary().first().single()
        item.totalCount shouldBe 3L
        item.unseenCount shouldBe 2L
    }

    @Test
    fun `categories are created, assigned, renamed and deleted`() = runTest {
        val watching = library.createCategory("En cours")
        val later = library.createCategory("Plus tard")
        library.observeCategories().first().map { it.name } shouldContainExactly listOf("En cours", "Plus tard")

        val id = library.addToLibrary(7L, anime("/a", "Frieren"), listOf(later))
        library.observeLibrary().first().single().category shouldBe later
        library.categoriesOf(id) shouldContainExactly listOf(later)

        library.setCategories(id, listOf(watching))
        library.observeLibrary().first().single().category shouldBe watching

        library.renameCategory(watching, "Je regarde")
        library.observeCategories().first().map { it.name } shouldContainExactly listOf("Je regarde", "Plus tard")

        library.deleteCategory(watching)
        library.observeCategories().first().map { it.name } shouldContainExactly listOf("Plus tard")
        library.observeLibrary().first().single().category shouldBe 0L
    }

    @Test
    fun `watching an episode marks it seen and dates the anime`() = runTest {
        val id = library.addToLibrary(7L, anime("/a", "Frieren"))
        library.syncEpisodes(id, listOf(episode("/e2", 2f), episode("/e1", 1f)))
        val e1 = library.observeEpisodes(id).first().single { it.url == "/e1" }

        library.markWatched(e1.id, at = 123_456L)

        library.observeEpisodes(id).first().single { it.url == "/e1" }.seen shouldBe true
        library.observeLibrary().first().single().lastSeen shouldBe 123_456L
    }

    @Test
    fun `progress is saved in milliseconds and marks seen past 85 percent`() = runTest {
        val id = library.addToLibrary(7L, anime("/a", "Frieren"))
        library.syncEpisodes(id, listOf(episode("/e1", 1f)))
        val e1 = library.observeEpisodes(id).first().single()

        library.saveProgress(e1.id, positionMs = 600_000L, durationMs = 1_440_000L)
        library.observeEpisodes(id).first().single().let {
            it.lastSecondSeen shouldBe 600_000L
            it.totalSeconds shouldBe 1_440_000L
            it.seen shouldBe false
        }

        library.saveProgress(e1.id, positionMs = 1_300_000L, durationMs = 1_440_000L)
        library.observeEpisodes(id).first().single().seen shouldBe true
    }

    @Test
    fun `starting an episode dates the anime without marking it seen`() = runTest {
        val id = library.addToLibrary(7L, anime("/a", "Frieren"))
        library.syncEpisodes(id, listOf(episode("/e1", 1f)))
        val e1 = library.observeEpisodes(id).first().single()

        library.recordHistory(e1.id, at = 42L)

        library.observeEpisodes(id).first().single().seen shouldBe false
        library.observeLibrary().first().single().lastSeen shouldBe 42L
    }

    @Test
    fun `the default category is not listed`() = runTest {
        library.observeCategories().first().shouldBeEmpty()
    }

    @Test
    fun `the library survives a reopen of the file`(@TempDir dir: File) = runTest {
        val file = File(dir, "anime.db")
        AnimeLibrary.open(file).use { it.addToLibrary(7L, anime("/a", "Frieren")) }

        AnimeLibrary.open(file).use { reopened ->
            reopened.observeLibrary().first().map { it.title } shouldContainExactly listOf("Frieren")
        }
        file.length() shouldNotBe 0L
    }
}

class AnimeLibraryFileTest {
    @Test
    fun `the file is released after transactions and close`(@TempDir dir: File) {
        val file = File(dir, "anime.db")
        AnimeLibrary.open(file).use { lib ->
            val id = lib.addToLibrary(7L, SAnime.create().apply { url = "/a"; title = "t" })
            lib.createCategory("x")
            lib.syncEpisodes(id, listOf(SEpisode.create().apply { url = "/e"; name = "e" }))
        }
        file.delete() shouldBe true
    }

    @Test
    fun `writes from several threads all land`(@TempDir dir: File) {
        AnimeLibrary.open(File(dir, "anime.db")).use { lib ->
            val threads = (1..8).map { n ->
                Thread { repeat(10) { i -> lib.addToLibrary(n.toLong(), SAnime.create().apply { url = "/$i"; title = "t$n-$i" }) } }
            }
            threads.forEach(Thread::start)
            threads.forEach(Thread::join)
            kotlinx.coroutines.runBlocking { lib.observeLibrary().first().size } shouldBe 80
        }
    }
}

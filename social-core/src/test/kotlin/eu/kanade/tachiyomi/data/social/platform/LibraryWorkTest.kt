package eu.kanade.tachiyomi.data.social.platform

import eu.kanade.tachiyomi.data.social.WorkSourceRef
import eu.kanade.tachiyomi.data.social.home.toLibraryEntry
import eu.kanade.tachiyomi.data.social.identity.WorkId
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class LibraryWorkTest {

    private fun work(thumbnail: String?) = LibraryWork(
        kind = WorkSourceRef.ANIME,
        id = 7L,
        sourceId = 42L,
        url = "/anime/1",
        title = "Frieren",
        thumbnailUrl = thumbnail,
        dateAdded = 1_000L,
        catalogId = "anilist:5",
        sourceRef = null,
    )

    @Test
    fun `a library work becomes the entry published in the library room`() {
        val entry = work("https://img/x.jpg").toLibraryEntry()
        val workId = WorkId.localStable(42L, "/anime/1")
        entry.kind shouldBe WorkSourceRef.ANIME
        entry.workId shouldBe workId.value
        entry.ids shouldBe mapOf("local" to workId.remoteId)
        entry.title shouldBe "Frieren"
        entry.coverUrl shouldBe "https://img/x.jpg"
        entry.addedAt shouldBe 1_000L
        entry.catalogId shouldBe "anilist:5"
    }

    @Test
    fun `a local cover is not published`() {
        work("content://cover").toLibraryEntry().coverUrl shouldBe null
        work(null).toLibraryEntry().coverUrl shouldBe null
    }
}

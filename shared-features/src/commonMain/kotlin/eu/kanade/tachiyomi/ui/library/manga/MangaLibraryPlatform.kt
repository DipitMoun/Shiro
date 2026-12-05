package eu.kanade.tachiyomi.ui.library.manga

import eu.kanade.tachiyomi.ui.library.LibraryTracker
import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.model.Chapter

/** Services of the app the manga library works with: downloads, covers, read status, trackers. */
interface MangaLibraryPlatform {
    val downloadChanges: Flow<Unit>
    fun getDownloadCount(manga: Manga): Int
    fun isQueuedOrDownloaded(manga: Manga, chapter: Chapter): Boolean
    fun downloadChapters(manga: Manga, chapters: List<Chapter>)
    fun deleteDownloads(manga: Manga)

    /** Next chapter to read, with the manga's chapter filters applied. */
    fun getNextUnread(manga: Manga, chapters: List<Chapter>): Chapter?
    suspend fun setReadStatus(manga: Manga, read: Boolean)

    /** Takes the manga out of the library, with its cached cover. */
    suspend fun removeFromLibrary(mangas: List<Manga>)

    fun loggedInTrackers(): List<LibraryTracker>
    fun loggedInTrackersFlow(): Flow<List<LibraryTracker>>
}

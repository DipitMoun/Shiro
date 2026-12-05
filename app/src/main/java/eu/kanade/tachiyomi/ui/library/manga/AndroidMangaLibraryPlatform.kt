package eu.kanade.tachiyomi.ui.library.manga

import eu.kanade.domain.entries.manga.interactor.UpdateManga
import eu.kanade.domain.items.chapter.interactor.SetReadStatus
import eu.kanade.tachiyomi.data.cache.MangaCoverCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.library.LibraryTracker
import eu.kanade.tachiyomi.ui.library.anime.toLibrary
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.removeCovers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.source.manga.service.MangaSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class AndroidMangaLibraryPlatform(
    private val downloadManager: MangaDownloadManager = Injekt.get(),
    private val downloadCache: MangaDownloadCache = Injekt.get(),
    private val coverCache: MangaCoverCache = Injekt.get(),
    private val sourceManager: MangaSourceManager = Injekt.get(),
    private val setReadStatus: SetReadStatus = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
) : MangaLibraryPlatform {

    override val downloadChanges: Flow<Unit> get() = downloadCache.changes

    override fun getDownloadCount(manga: Manga): Int = downloadManager.getDownloadCount(manga)

    override fun isQueuedOrDownloaded(manga: Manga, chapter: Chapter): Boolean =
        downloadManager.getQueuedDownloadOrNull(chapter.id) != null ||
            downloadManager.isChapterDownloaded(chapter.name, chapter.scanlator, manga.title, manga.source)

    override fun downloadChapters(manga: Manga, chapters: List<Chapter>) {
        downloadManager.downloadChapters(manga, chapters)
    }

    override fun deleteDownloads(manga: Manga) {
        val source = sourceManager.get(manga.source) as? HttpSource ?: return
        downloadManager.deleteManga(manga, source)
    }

    override fun getNextUnread(manga: Manga, chapters: List<Chapter>): Chapter? =
        chapters.getNextUnread(manga, downloadManager)

    override suspend fun setReadStatus(manga: Manga, read: Boolean) {
        setReadStatus.await(manga = manga, read = read)
    }

    override suspend fun removeFromLibrary(mangas: List<Manga>) {
        val toDelete = mangas.map {
            it.removeCovers(coverCache)
            MangaUpdate(favorite = false, id = it.id)
        }
        updateManga.awaitAll(toDelete)
    }

    override fun loggedInTrackers(): List<LibraryTracker> = trackerManager.loggedInTrackers().map { it.toLibrary() }

    override fun loggedInTrackersFlow(): Flow<List<LibraryTracker>> =
        trackerManager.loggedInTrackersFlow().map { list -> list.map { it.toLibrary() } }
}

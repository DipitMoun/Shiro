package shiro.desktop.shared

import eu.kanade.presentation.library.LibraryPlatform
import eu.kanade.tachiyomi.ui.library.LibraryTracker
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryPlatform
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.chapter.model.ChapterUpdate
import tachiyomi.domain.items.chapter.repository.ChapterRepository
import tachiyomi.domain.items.chapter.service.getChapterSort
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.items.episode.model.EpisodeUpdate
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import tachiyomi.domain.items.episode.service.getEpisodeSort

// The PC has no downloads and no trackers yet: counts are zero, download actions do nothing
// and the tracker filters stay empty.

class DesktopAnimeLibraryPlatform(
    private val animes: AnimeRepository,
    private val episodes: EpisodeRepository,
) : AnimeLibraryPlatform {
    // One emission: the library combine waits for every source before its first list.
    override val downloadChanges: Flow<Unit> = flowOf(Unit)
    override fun getDownloadCount(anime: Anime): Int = 0
    override fun isQueuedOrDownloaded(anime: Anime, episode: Episode): Boolean = false
    override fun downloadEpisodes(anime: Anime, episodes: List<Episode>) {}
    override fun deleteDownloads(anime: Anime) {}

    override fun getNextUnseen(anime: Anime, episodes: List<Episode>): Episode? =
        episodes.sortedWith(getEpisodeSort(anime)).let { sorted ->
            if (anime.sortDescending()) sorted.findLast { !it.seen } else sorted.find { !it.seen }
        }

    override suspend fun setSeenStatus(anime: Anime, seen: Boolean) {
        val updates = episodes.getEpisodeByAnimeId(anime.id)
            .filter { it.seen != seen }
            .map { EpisodeUpdate(id = it.id, seen = seen, lastSecondSeen = if (seen) null else 0L) }
        if (updates.isNotEmpty()) episodes.updateAllEpisodes(updates)
    }

    override suspend fun removeFromLibrary(animes: List<Anime>) {
        this.animes.updateAllAnime(animes.map { AnimeUpdate(id = it.id, favorite = false) })
    }

    override fun loggedInTrackers(): List<LibraryTracker> = emptyList()
    override fun loggedInTrackersFlow(): Flow<List<LibraryTracker>> = flowOf(emptyList())
}

class DesktopMangaLibraryPlatform(
    private val mangas: MangaRepository,
    private val chapters: ChapterRepository,
) : MangaLibraryPlatform {
    // One emission: the library combine waits for every source before its first list.
    override val downloadChanges: Flow<Unit> = flowOf(Unit)
    override fun getDownloadCount(manga: Manga): Int = 0
    override fun isQueuedOrDownloaded(manga: Manga, chapter: Chapter): Boolean = false
    override fun downloadChapters(manga: Manga, chapters: List<Chapter>) {}
    override fun deleteDownloads(manga: Manga) {}

    override fun getNextUnread(manga: Manga, chapters: List<Chapter>): Chapter? =
        chapters.sortedWith(getChapterSort(manga)).let { sorted ->
            if (manga.sortDescending()) sorted.findLast { !it.read } else sorted.find { !it.read }
        }

    override suspend fun setReadStatus(manga: Manga, read: Boolean) {
        val updates = chapters.getChapterByMangaId(manga.id)
            .filter { it.read != read }
            .map { ChapterUpdate(id = it.id, read = read, lastPageRead = if (read) null else 0L) }
        if (updates.isNotEmpty()) chapters.updateAllChapters(updates)
    }

    override suspend fun removeFromLibrary(mangas: List<Manga>) {
        this.mangas.updateAllManga(mangas.map { MangaUpdate(id = it.id, favorite = false) })
    }

    override fun loggedInTrackers(): List<LibraryTracker> = emptyList()
    override fun loggedInTrackersFlow(): Flow<List<LibraryTracker>> = flowOf(emptyList())
}

class DesktopLibraryPlatform : LibraryPlatform {
    override fun isEpisodeDownloaded(episodeName: String, scanlator: String?, animeTitle: String, sourceId: Long) = false
    override fun isChapterDownloaded(chapterName: String, scanlator: String?, mangaTitle: String, sourceId: Long) = false
    override fun multiSourceCatalogId(anime: Anime): String? = null
}

package eu.kanade.tachiyomi.ui.library.anime

import eu.kanade.domain.entries.anime.interactor.UpdateAnime
import eu.kanade.domain.items.episode.interactor.SetSeenStatus
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.cache.AnimeBackgroundCache
import eu.kanade.tachiyomi.data.cache.AnimeCoverCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.library.LibraryTracker
import eu.kanade.tachiyomi.util.episode.getNextUnseen
import eu.kanade.tachiyomi.util.removeBackgrounds
import eu.kanade.tachiyomi.util.removeCovers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class AndroidAnimeLibraryPlatform(
    private val downloadManager: AnimeDownloadManager = Injekt.get(),
    private val downloadCache: AnimeDownloadCache = Injekt.get(),
    private val coverCache: AnimeCoverCache = Injekt.get(),
    private val backgroundCache: AnimeBackgroundCache = Injekt.get(),
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val setSeenStatus: SetSeenStatus = Injekt.get(),
    private val updateAnime: UpdateAnime = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
) : AnimeLibraryPlatform {

    override val downloadChanges: Flow<Unit> get() = downloadCache.changes

    override fun getDownloadCount(anime: Anime): Int = downloadManager.getDownloadCount(anime)

    override fun isQueuedOrDownloaded(anime: Anime, episode: Episode): Boolean =
        downloadManager.getQueuedDownloadOrNull(episode.id) != null ||
            downloadManager.isEpisodeDownloaded(episode.name, episode.scanlator, anime.title, anime.source)

    override fun downloadEpisodes(anime: Anime, episodes: List<Episode>) {
        downloadManager.downloadEpisodes(anime, episodes)
    }

    override fun deleteDownloads(anime: Anime) {
        val source = sourceManager.get(anime.source) as? AnimeHttpSource ?: return
        downloadManager.deleteAnime(anime, source)
    }

    override fun getNextUnseen(anime: Anime, episodes: List<Episode>): Episode? =
        episodes.getNextUnseen(anime, downloadManager)

    override suspend fun setSeenStatus(anime: Anime, seen: Boolean) {
        setSeenStatus.await(anime = anime, seen = seen)
    }

    override suspend fun removeFromLibrary(animes: List<Anime>) {
        val toDelete = animes.map {
            it.removeCovers(coverCache)
            it.removeBackgrounds(backgroundCache)
            AnimeUpdate(favorite = false, id = it.id)
        }
        updateAnime.awaitAll(toDelete)
    }

    override fun loggedInTrackers(): List<LibraryTracker> = trackerManager.loggedInTrackers().map { it.toLibrary() }

    override fun loggedInTrackersFlow(): Flow<List<LibraryTracker>> =
        trackerManager.loggedInTrackersFlow().map { list -> list.map { it.toLibrary() } }
}

internal fun Tracker.toLibrary() = LibraryTracker(
    id = id,
    name = name,
    animeScore = { animeService.get10PointScore(it) },
    mangaScore = { mangaService.get10PointScore(it) },
)

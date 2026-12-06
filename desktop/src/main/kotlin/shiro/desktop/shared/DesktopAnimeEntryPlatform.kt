package shiro.desktop.shared

import eu.kanade.domain.entries.anime.model.toSAnime
import eu.kanade.domain.track.model.AutoTrackState
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.ui.entries.anime.AnimeEntryPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import shiro.library.AnimeLibrary
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.items.episode.model.EpisodeUpdate
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import tachiyomi.domain.items.episode.service.getEpisodeSort

/**
 * The work screen on the PC. No downloads, trackers or torrent server yet: those entries stay
 * empty. Details and episodes come from the source the same way as on Android
 * (getAnimeEpisodeUpdate), stored through the PC library.
 */
class DesktopAnimeEntryPlatform(
    private val animes: AnimeRepository,
    private val episodes: EpisodeRepository,
    private val library: AnimeLibrary,
) : AnimeEntryPlatform {

    override val autoTrackState = AutoTrackState.NEVER
    override val showNextEpisodeAirTime = false
    override val trackOnAddingToLibrary = false
    override val useExternalDownloader = false
    override val isTorrentEnabled = false

    override val downloadChanges: Flow<Unit> = flowOf(Unit)
    override fun downloadUpdates(): Flow<AnimeDownload> = emptyFlow()
    override fun queuedDownload(episodeId: Long): AnimeDownload? = null
    override fun isEpisodeDownloaded(episode: Episode, anime: Anime) = false
    override fun downloadCount(anime: Anime) = 0
    override fun startDownloadNow(episodeId: Long) = Unit
    override fun startDownloads() = Unit
    override fun cancelDownloads(downloads: List<AnimeDownload>) = Unit
    override fun downloadEpisodes(anime: Anime, episodes: List<Episode>, alt: Boolean, video: Video?) = Unit
    override fun deleteEpisodes(episodes: List<Episode>, anime: Anime, source: AnimeSource) = Unit
    override fun deleteAnime(anime: Anime, source: AnimeSource) = Unit
    override suspend fun episodesToAutoDownload(anime: Anime, episodes: List<Episode>) = emptyList<Episode>()

    override fun nextUnseen(anime: Anime, episodes: List<Episode>): Episode? {
        val sorted = episodes.sortedWith(getEpisodeSort(anime))
        return if (anime.sortDescending()) sorted.findLast { !it.seen } else sorted.find { !it.seen }
    }

    override suspend fun updateFavorite(animeId: Long, favorite: Boolean): Boolean = animes.updateAnime(
        AnimeUpdate(id = animeId, favorite = favorite, dateAdded = if (favorite) System.currentTimeMillis() else 0),
    )

    override suspend fun removeCovers(anime: Anime) = Unit

    override suspend fun updateFetchInterval(anime: Anime): Boolean =
        animes.updateAnime(AnimeUpdate(id = anime.id, fetchInterval = anime.fetchInterval))

    override suspend fun setSeen(episodes: List<Episode>, seen: Boolean) {
        this.episodes.updateAllEpisodes(
            episodes.filter { it.seen != seen }.map {
                EpisodeUpdate(id = it.id, seen = seen, lastSecondSeen = if (seen) null else 0L)
            },
        )
    }

    override suspend fun syncRelated(anime: Anime, forceRefresh: Boolean) = Unit

    override suspend fun fetchEpisodes(
        source: AnimeSource,
        anime: Anime,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
        manualFetch: Boolean,
    ): List<Episode> = withContext(Dispatchers.IO) {
        val known = episodes.getEpisodeByAnimeId(anime.id).sortedBy { it.sourceOrder }
        val update = source.getAnimeEpisodeUpdate(
            anime = anime.toSAnime(),
            episodes = known.map { it.toSEpisode() },
            fetchDetails = fetchDetails,
            fetchEpisodes = fetchEpisodes,
        )
        val remote = update.anime
        val remoteTitle = runCatching { remote.title }.getOrDefault("")
        animes.updateAnime(
            AnimeUpdate(
                id = anime.id,
                title = remoteTitle.takeIf { it.isNotEmpty() && !anime.favorite },
                author = remote.author,
                artist = remote.artist,
                description = remote.description,
                genre = remote.getGenres(),
                thumbnailUrl = remote.thumbnail_url?.takeIf { it.isNotEmpty() },
                backgroundUrl = remote.background_url?.takeIf { it.isNotEmpty() },
                status = remote.status.toLong(),
                updateStrategy = remote.update_strategy,
                initialized = true,
            ),
        )
        if (fetchEpisodes) {
            val knownUrls = known.mapTo(HashSet()) { it.url }
            library.syncEpisodes(anime.id, update.episodes)
            episodes.getEpisodeByAnimeId(anime.id).filter { it.url !in knownUrls }
        } else {
            emptyList()
        }
    }

    // Season works are not on the PC yet: nothing to fetch.
    override suspend fun fetchSeasons(
        source: AnimeSource,
        anime: Anime,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
        manualFetch: Boolean,
    ): List<Anime> = emptyList()

    override fun tracking(anime: Anime, source: AnimeSource): Flow<Pair<Int, Boolean>> = flowOf(0 to false)
    override fun trackChanges(anime: Anime): Flow<Unit> = emptyFlow()
    override suspend fun loadAiringTime(anime: Anime, manualFetch: Boolean) =
        anime.nextEpisodeToAir to anime.nextEpisodeAiringAt
    override suspend fun bindEnhancedTrackers(anime: Anime, source: AnimeSource) = Unit
    override suspend fun refreshTracks(animeId: Long) = Unit
    override suspend fun tracksBehind(animeId: Long, episodeNumber: Double) = false
    override suspend fun trackEpisode(animeId: Long, episodeNumber: Double) = Unit

    override suspend fun prepareSource(source: AnimeSource) = Unit
    override fun needsDownloadBeforePlay(source: AnimeSource) = false
    override fun isLocal(anime: Anime) = false

    override fun errorMessage(error: Throwable): String = error.message ?: error::class.simpleName.orEmpty()
    override fun toast(message: String) = Unit
}

private fun Episode.toSEpisode(): SEpisode = SEpisode.create().also {
    it.url = url
    it.name = name
    it.date_upload = dateUpload
    it.episode_number = episodeNumber.toFloat()
    it.fillermark = fillermark
    it.scanlator = scanlator
    it.summary = summary
    it.preview_url = previewUrl
    it.memo = memo
}

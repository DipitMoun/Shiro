package eu.kanade.tachiyomi.ui.entries.anime

import eu.kanade.domain.track.model.AutoTrackState
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.model.Episode

/**
 * What the shared work screen needs from the app it runs in. Android hands it its download
 * manager, cover cache, trackers, torrent server and Telegram source; the desktop app answers
 * with what it has (no downloads or trackers yet).
 */
interface AnimeEntryPlatform {

    // Preferences

    val autoTrackState: AutoTrackState
    val showNextEpisodeAirTime: Boolean
    val trackOnAddingToLibrary: Boolean
    val useExternalDownloader: Boolean
    val isTorrentEnabled: Boolean

    // Downloads

    /** Emits when the downloaded files or the queue change. Must emit at least once. */
    val downloadChanges: Flow<Unit>

    /** Status and progress changes of the queued downloads. */
    fun downloadUpdates(): Flow<AnimeDownload>

    fun queuedDownload(episodeId: Long): AnimeDownload?

    fun isEpisodeDownloaded(episode: Episode, anime: Anime): Boolean

    fun downloadCount(anime: Anime): Int

    fun startDownloadNow(episodeId: Long)

    fun startDownloads()

    fun cancelDownloads(downloads: List<AnimeDownload>)

    fun downloadEpisodes(anime: Anime, episodes: List<Episode>, alt: Boolean, video: Video?)

    fun deleteEpisodes(episodes: List<Episode>, anime: Anime, source: AnimeSource)

    fun deleteAnime(anime: Anime, source: AnimeSource)

    /** The new episodes the user's auto-download rules pick. */
    suspend fun episodesToAutoDownload(anime: Anime, episodes: List<Episode>): List<Episode>

    /** Next unseen episode with the download filter of the work applied. */
    fun nextUnseen(anime: Anime, episodes: List<Episode>): Episode?

    // Library

    suspend fun updateFavorite(animeId: Long, favorite: Boolean): Boolean

    /** Drops the cached covers of a work leaving the library. */
    suspend fun removeCovers(anime: Anime)

    /** Drops the cached background of a work leaving the library. */
    suspend fun removeBackgrounds(anime: Anime) = Unit

    suspend fun updateFetchInterval(anime: Anime): Boolean

    suspend fun setSeen(episodes: List<Episode>, seen: Boolean)

    suspend fun syncRelated(anime: Anime, forceRefresh: Boolean)

    /** Fetches details and episodes from the source; returns the new episodes. Throws on failure. */
    suspend fun fetchEpisodes(
        source: AnimeSource,
        anime: Anime,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
        manualFetch: Boolean,
    ): List<Episode>

    /** Fetches details and seasons from the source; returns the new seasons. Throws on failure. */
    suspend fun fetchSeasons(
        source: AnimeSource,
        anime: Anime,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
        manualFetch: Boolean,
    ): List<Anime>

    // Tracking

    /** Number of tracks of the work, and whether a tracker is logged in. Must emit at least once. */
    fun tracking(anime: Anime, source: AnimeSource): Flow<Pair<Int, Boolean>>

    /** Emits when the tracks of the work change, to reload the next airing time. */
    fun trackChanges(anime: Anime): Flow<Unit>

    /** Next episode number and its airing time (seconds), from the trackers or AniChart. */
    suspend fun loadAiringTime(anime: Anime, manualFetch: Boolean): Pair<Int, Long>

    suspend fun bindEnhancedTrackers(anime: Anime, source: AnimeSource)

    /** Refreshes the tracks; errors are shown by the platform. */
    suspend fun refreshTracks(animeId: Long)

    /** Whether a track is behind [episodeNumber]. */
    suspend fun tracksBehind(animeId: Long, episodeNumber: Double): Boolean

    suspend fun trackEpisode(animeId: Long, episodeNumber: Double)

    // Sources

    /** Starts what the source needs before fetching (the torrent server). */
    suspend fun prepareSource(source: AnimeSource)

    /** Whether the episodes of this source must be downloaded before playing (Telegram). */
    fun needsDownloadBeforePlay(source: AnimeSource): Boolean

    fun isLocal(anime: Anime): Boolean

    // Messages

    fun errorMessage(error: Throwable): String

    fun toast(message: String)
}

/** Pauses a flow while the screen is not visible. Android uses the lifecycle. */
interface FlowGate {
    fun <T> gate(flow: Flow<T>): Flow<T>

    companion object {
        val Open = object : FlowGate {
            override fun <T> gate(flow: Flow<T>): Flow<T> = flow
        }
    }
}

package eu.kanade.tachiyomi.ui.entries.anime

import android.app.Application
import aniyomi.core.common.torrent.TorrentPreferences
import aniyomi.core.common.torrent.TorrentServerUtils
import eu.kanade.domain.entries.anime.interactor.SyncRelatedAnimeWithSource
import eu.kanade.domain.entries.anime.interactor.UpdateAnime
import eu.kanade.domain.items.episode.interactor.SetSeenStatus
import eu.kanade.domain.track.anime.interactor.AddAnimeTracks
import eu.kanade.domain.track.anime.interactor.RefreshAnimeTracks
import eu.kanade.domain.track.anime.interactor.TrackEpisode
import eu.kanade.domain.track.model.AutoTrackState
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.data.telegram.source.TelegramAnimeSource
import eu.kanade.tachiyomi.data.torrent.service.TorrentServerService
import eu.kanade.tachiyomi.data.track.EnhancedAnimeTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.anime.isSourceForTorrents
import eu.kanade.tachiyomi.ui.entries.anime.track.AnimeTrackItem
import eu.kanade.tachiyomi.util.AniChartApi
import eu.kanade.tachiyomi.util.episode.getNextUnseen
import eu.kanade.tachiyomi.util.removeBackgrounds
import eu.kanade.tachiyomi.util.removeCovers
import eu.kanade.tachiyomi.util.system.toast
import androidx.lifecycle.flowWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.first
import logcat.LogPriority
import mihon.domain.items.episode.interactor.FilterEpisodesForDownload
import mihon.domain.source.interactor.UpdateAnimeFromRemote
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.track.anime.interactor.GetAnimeTracks
import tachiyomi.i18n.MR
import tachiyomi.source.local.entries.anime.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** The work screen on Android: the download manager, the trackers, the torrent server. */
class AndroidAnimeEntryPlatform(
    private val app: Application = Injekt.get(),
    private val downloadManager: AnimeDownloadManager = Injekt.get(),
    private val downloadCache: AnimeDownloadCache = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    private val torrentPreferences: TorrentPreferences = Injekt.get(),
    private val torrentServerUtils: TorrentServerUtils = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val getTracks: GetAnimeTracks = Injekt.get(),
    private val addTracks: AddAnimeTracks = Injekt.get(),
    private val refreshTracks: RefreshAnimeTracks = Injekt.get(),
    private val trackEpisode: TrackEpisode = Injekt.get(),
    private val updateAnime: UpdateAnime = Injekt.get(),
    private val setSeenStatus: SetSeenStatus = Injekt.get(),
    private val syncRelatedAnimeWithSource: SyncRelatedAnimeWithSource = Injekt.get(),
    private val updateAnimeFromRemote: UpdateAnimeFromRemote = Injekt.get(),
    private val filterEpisodesForDownload: FilterEpisodesForDownload = Injekt.get(),
) : AnimeEntryPlatform {

    override val autoTrackState: AutoTrackState
        get() = trackPreferences.autoUpdateTrackOnMarkRead().get()
    override val showNextEpisodeAirTime: Boolean
        get() = trackPreferences.showNextEpisodeAiringTime().get()
    override val trackOnAddingToLibrary: Boolean
        get() = trackPreferences.trackOnAddingToLibrary().get()
    override val useExternalDownloader: Boolean
        get() = downloadPreferences.useExternalDownloader().get()
    override val isTorrentEnabled: Boolean
        get() = torrentPreferences.torrServerEnable().get()

    override val downloadChanges: Flow<Unit> =
        combine(downloadCache.changes, downloadManager.queueState) { _, _ -> }

    override fun downloadUpdates(): Flow<AnimeDownload> =
        merge(downloadManager.statusFlow(), downloadManager.progressFlow())

    override fun queuedDownload(episodeId: Long): AnimeDownload? = downloadManager.getQueuedDownloadOrNull(episodeId)

    override fun isEpisodeDownloaded(episode: Episode, anime: Anime): Boolean =
        downloadManager.isEpisodeDownloaded(episode.name, episode.scanlator, anime.title, anime.source)

    override fun downloadCount(anime: Anime): Int = downloadManager.getDownloadCount(anime)

    override fun startDownloadNow(episodeId: Long) = downloadManager.startDownloadNow(episodeId)

    override fun startDownloads() = downloadManager.startDownloads()

    override fun cancelDownloads(downloads: List<AnimeDownload>) = downloadManager.cancelQueuedDownloads(downloads)

    override fun downloadEpisodes(anime: Anime, episodes: List<Episode>, alt: Boolean, video: Video?) =
        downloadManager.downloadEpisodes(anime, episodes, true, alt, video)

    override fun deleteEpisodes(episodes: List<Episode>, anime: Anime, source: AnimeSource) =
        downloadManager.deleteEpisodes(episodes, anime, source)

    override fun deleteAnime(anime: Anime, source: AnimeSource) = downloadManager.deleteAnime(anime, source)

    override suspend fun episodesToAutoDownload(anime: Anime, episodes: List<Episode>): List<Episode> =
        filterEpisodesForDownload.await(anime, episodes)

    override fun nextUnseen(anime: Anime, episodes: List<Episode>): Episode? =
        episodes.getNextUnseen(anime, downloadManager)

    override suspend fun updateFavorite(animeId: Long, favorite: Boolean): Boolean =
        updateAnime.awaitUpdateFavorite(animeId, favorite)

    override suspend fun removeCovers(anime: Anime) {
        if (anime.removeCovers() != anime) {
            updateAnime.awaitUpdateCoverLastModified(anime.id)
        }
    }

    override suspend fun removeBackgrounds(anime: Anime) {
        val updated = anime.removeBackgrounds(Injekt.get())
        if (updated != anime) {
            updateAnime.await(AnimeUpdate(id = anime.id, backgroundLastModified = updated.backgroundLastModified))
        }
    }

    override suspend fun updateFetchInterval(anime: Anime): Boolean = updateAnime.awaitUpdateFetchInterval(anime)

    override suspend fun setSeen(episodes: List<Episode>, seen: Boolean) {
        setSeenStatus.await(seen = seen, episodes = episodes.toTypedArray())
    }

    override suspend fun syncRelated(anime: Anime, forceRefresh: Boolean) =
        syncRelatedAnimeWithSource.await(anime, forceRefresh)

    override suspend fun fetchEpisodes(
        source: AnimeSource,
        anime: Anime,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
        manualFetch: Boolean,
    ): List<Episode> = updateAnimeFromRemote.awaitEpisodesUpdate(
        source = source,
        anime = anime,
        fetchDetails = fetchDetails,
        fetchEpisodes = fetchEpisodes,
        manualFetch = manualFetch,
    ).getOrThrow().newEpisodes

    override suspend fun fetchSeasons(
        source: AnimeSource,
        anime: Anime,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
        manualFetch: Boolean,
    ): List<Anime> = updateAnimeFromRemote.awaitSeasonsUpdate(
        source = source,
        anime = anime,
        fetchDetails = fetchDetails,
        fetchSeasons = fetchSeasons,
        manualFetch = manualFetch,
    ).getOrThrow().newSeasons

    override fun tracking(anime: Anime, source: AnimeSource): Flow<Pair<Int, Boolean>> = combine(
        getTracks.subscribe(anime.id).catch { logcat(LogPriority.ERROR, it) },
        trackerManager.loggedInTrackersFlow(),
    ) { animeTracks, loggedInTrackers ->
        // Show only if the service supports this anime's source
        val supportedTrackers = loggedInTrackers.filter { (it as? EnhancedAnimeTracker)?.accept(source) ?: true }
        val supportedTrackerIds = supportedTrackers.map { it.id }.toHashSet()
        animeTracks.count { it.trackerId in supportedTrackerIds } to supportedTrackers.isNotEmpty()
    }

    override fun trackChanges(anime: Anime): Flow<Unit> = combine(
        getTracks.subscribe(anime.id).catch { logcat(LogPriority.ERROR, it) },
        trackerManager.loggedInTrackersFlow(),
    ) { animeTracks, loggedInTrackers ->
        loggedInTrackers.map { service -> animeTracks.find { it.trackerId == service.id } to service.id }
    }.map { }

    override suspend fun loadAiringTime(anime: Anime, manualFetch: Boolean): Pair<Int, Long> {
        val animeTracks = getTracks.subscribe(anime.id).first()
        val trackItems = trackerManager.loggedInTrackersFlow().first()
            .map { service -> AnimeTrackItem(animeTracks.find { it.trackerId == service.id }, service) }
        return AniChartApi().loadAiringTime(anime, trackItems, manualFetch)
    }

    override suspend fun bindEnhancedTrackers(anime: Anime, source: AnimeSource) {
        addTracks.bindEnhancedTrackers(anime, source)
    }

    override suspend fun refreshTracks(animeId: Long) {
        refreshTracks.await(animeId)
            .filter { it.first != null }
            .forEach { (track, e) ->
                logcat(LogPriority.ERROR, e) {
                    "Failed to refresh track data animeId=$animeId for service ${track!!.id}"
                }
                withUIContext {
                    app.toast(app.stringResource(MR.strings.track_error, track!!.name, e.message ?: ""))
                }
            }
    }

    override suspend fun tracksBehind(animeId: Long, episodeNumber: Double): Boolean =
        getTracks.await(animeId).any { track -> episodeNumber > track.lastEpisodeSeen }

    override suspend fun trackEpisode(animeId: Long, episodeNumber: Double) {
        trackEpisode.await(app, animeId, episodeNumber)
    }

    override suspend fun prepareSource(source: AnimeSource) {
        if (isTorrentEnabled && source.isSourceForTorrents()) {
            TorrentServerService.start()
            TorrentServerService.wait(10)
            torrentServerUtils.setTrackersList()
        }
    }

    override fun needsDownloadBeforePlay(source: AnimeSource): Boolean = source.id == TelegramAnimeSource.ID

    override fun isLocal(anime: Anime): Boolean = anime.isLocal()

    override fun errorMessage(error: Throwable): String = with(app) { error.formattedMessage }

    override fun toast(message: String) {
        app.toast(message)
    }
}

/** Collects the screen flows only while the screen is at least started, as before. */
class LifecycleGate(private val lifecycle: androidx.lifecycle.Lifecycle) : FlowGate {
    override fun <T> gate(flow: Flow<T>): Flow<T> = flow.flowWithLifecycle(lifecycle)
}

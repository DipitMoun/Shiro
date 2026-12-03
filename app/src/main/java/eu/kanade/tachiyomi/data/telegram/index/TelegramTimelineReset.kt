package eu.kanade.tachiyomi.data.telegram.index

import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.telegram.TelegramLog
import eu.kanade.tachiyomi.data.telegram.TelegramPreferences
import eu.kanade.tachiyomi.data.telegram.TelegramUrls
import eu.kanade.tachiyomi.data.telegram.source.TelegramAnimeSource
import eu.kanade.tachiyomi.data.telegram.source.TelegramMangaSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Remise à zéro unique au passage à la lecture chronologique (décidée le 03/12/2026) : les œuvres
 * Telegram repartent de rien et se construisent sous les yeux de l'utilisateur.
 *
 * Effacé : les index des canaux, les réglages manuels sur les œuvres (fusions, renommages, œuvres
 * masquées), les œuvres Telegram de la bibliothèque et leurs chapitres ou épisodes téléchargés.
 * Gardé : la connexion Telegram, les canaux choisis et leur ordre, le titre forcé d'un canal, les
 * œuvres enregistrées, le cache des fiches (AniList, IA).
 *
 * Le salon bibliothèque Matrix suit tout seul : les entrées retirées y sont effacées, sans message.
 */
object TelegramTimelineReset {

    /** À changer pour imposer une nouvelle remise à zéro. */
    private const val RESET_VERSION = 1

    private val mutex = Mutex()

    suspend fun runIfNeeded() {
        val preferences = Injekt.get<TelegramPreferences>()
        if (preferences.timelineResetVersion >= RESET_VERSION) return
        mutex.withLock {
            if (preferences.timelineResetVersion >= RESET_VERSION) return
            val start = System.currentTimeMillis()
            Injekt.get<TelegramIndexStore>().deleteAllChannels()
            Injekt.get<TelegramWorkOverrideStore>().update { TelegramWorkOverrides() }
            val (manga, anime) = clearLibrary()
            preferences.lastGlobalSync = 0L
            preferences.timelineResetVersion = RESET_VERSION
            TelegramLog.i(
                "reset",
                "remise à zéro Telegram faite en ${System.currentTimeMillis() - start} ms : index et réglages manuels effacés, " +
                    "bibliothèque : $manga mangas et $anime animés retirés avec leurs téléchargements",
            )
        }
    }

    private suspend fun clearLibrary(): Pair<Int, Int> {
        val mangaRepository = Injekt.get<MangaRepository>()
        val animeRepository = Injekt.get<AnimeRepository>()
        val mangaSource = Injekt.get<MangaSourceManager>().get(TelegramMangaSource.ID)
        val animeSource = Injekt.get<AnimeSourceManager>().get(TelegramAnimeSource.ID)
        val mangaDownloads = Injekt.get<MangaDownloadManager>()
        val animeDownloads = Injekt.get<AnimeDownloadManager>()

        // Les œuvres enregistrées (« saved ») ne viennent pas de l'index : elles restent.
        fun fromIndex(url: String) = !url.startsWith(TelegramUrls.SCHEME + "saved/")

        val mangas = mangaRepository.getMangaFavoritesBySourceId(TelegramMangaSource.ID).first().filter { fromIndex(it.url) }
        mangas.forEach { manga ->
            runCatching {
                if (mangaSource != null) mangaDownloads.deleteManga(manga, mangaSource)
                mangaRepository.updateManga(MangaUpdate(id = manga.id, favorite = false))
            }.onFailure { TelegramLog.w("reset", "manga ${TelegramLog.clip(manga.title)} : ${it.message}") }
        }
        val animes = animeRepository.getAnimeFavoritesBySourceId(TelegramAnimeSource.ID).first().filter { fromIndex(it.url) }
        animes.forEach { anime ->
            runCatching {
                if (animeSource != null) animeDownloads.deleteAnime(anime, animeSource)
                animeRepository.updateAnime(AnimeUpdate(id = anime.id, favorite = false))
            }.onFailure { TelegramLog.w("reset", "animé ${TelegramLog.clip(anime.title)} : ${it.message}") }
        }
        return mangas.size to animes.size
    }
}

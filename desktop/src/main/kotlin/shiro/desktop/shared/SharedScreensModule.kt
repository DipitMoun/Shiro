package shiro.desktop.shared

import shiro.library.AnimeLibrary
import eu.kanade.tachiyomi.ui.entries.anime.AnimeEntryPlatform
import eu.kanade.domain.entries.anime.interactor.SetAnimeViewerFlags
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.items.episode.interactor.UpdateEpisode
import tachiyomi.domain.entries.anime.interactor.GetRelatedAnime
import tachiyomi.domain.items.season.interactor.SetAnimeDefaultSeasonFlags
import tachiyomi.domain.entries.anime.interactor.SetAnimeSeasonFlags
import tachiyomi.domain.items.episode.interactor.SetAnimeDefaultEpisodeFlags
import tachiyomi.domain.entries.anime.interactor.SetAnimeEpisodeFlags
import tachiyomi.domain.entries.anime.interactor.GetAnimeFavorites
import tachiyomi.domain.entries.anime.interactor.GetDuplicateLibraryAnime
import tachiyomi.domain.entries.anime.interactor.GetAnimeWithEpisodesAndSeasons
import tachiyomi.data.entries.anime.AnimeRelationRepositoryImpl
import tachiyomi.domain.entries.anime.repository.AnimeRelationRepository
import eu.kanade.tachiyomi.ui.player.settings.GesturePreferences
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import androidx.compose.ui.graphics.ImageBitmap
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.library.LibraryPlatform
import eu.kanade.presentation.util.DesktopImageLoader
import eu.kanade.shared.SharedDesktop
import eu.kanade.tachiyomi.data.collection.CollectionMetadataManager
import eu.kanade.tachiyomi.data.multisource.MultiSourceMappingStore
import eu.kanade.tachiyomi.data.multisource.MultiSourceMedia
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkOpener
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkStore
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryPlatform
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryPlatform
import shiro.desktop.anime.Covers
import shiro.desktop.ui.decodeImage
import shiro.extensions.ExtensionHost
import tachiyomi.core.common.preference.FilePreferenceStore
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.data.DesktopAnimeDatabase
import tachiyomi.data.DesktopMangaDatabase
import tachiyomi.data.category.anime.AnimeCategoryRepositoryImpl
import tachiyomi.data.category.manga.MangaCategoryRepositoryImpl
import tachiyomi.data.entries.anime.AnimeRepositoryImpl
import tachiyomi.data.entries.manga.MangaRepositoryImpl
import tachiyomi.data.history.anime.AnimeHistoryRepositoryImpl
import tachiyomi.data.history.manga.MangaHistoryRepositoryImpl
import tachiyomi.data.items.chapter.ChapterRepositoryImpl
import tachiyomi.data.items.episode.EpisodeRepositoryImpl
import tachiyomi.data.track.anime.AnimeTrackRepositoryImpl
import tachiyomi.data.track.manga.MangaTrackRepositoryImpl
import tachiyomi.domain.category.anime.interactor.GetVisibleAnimeCategories
import tachiyomi.domain.category.anime.interactor.SetAnimeCategories
import tachiyomi.domain.category.anime.interactor.SetAnimeDisplayMode
import tachiyomi.domain.category.anime.interactor.SetSortModeForAnimeCategory
import tachiyomi.domain.category.anime.repository.AnimeCategoryRepository
import tachiyomi.domain.category.manga.interactor.GetVisibleMangaCategories
import tachiyomi.domain.category.manga.interactor.SetMangaCategories
import tachiyomi.domain.category.manga.interactor.SetMangaDisplayMode
import tachiyomi.domain.category.manga.interactor.SetSortModeForMangaCategory
import tachiyomi.domain.category.manga.repository.MangaCategoryRepository
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.history.anime.interactor.GetNextEpisodes
import tachiyomi.domain.history.anime.repository.AnimeHistoryRepository
import tachiyomi.domain.history.manga.interactor.GetNextChapters
import tachiyomi.domain.history.manga.repository.MangaHistoryRepository
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.items.chapter.repository.ChapterRepository
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.track.anime.interactor.GetTracksPerAnime
import tachiyomi.domain.track.anime.repository.AnimeTrackRepository
import tachiyomi.domain.track.manga.interactor.GetTracksPerManga
import tachiyomi.domain.track.manga.repository.MangaTrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.api.get
import java.io.File

/**
 * What the shared screens (library first) pull from Injekt, the way the Android AppModule
 * provides it: the same repositories on the PC's SQLite files, the PC's preferences, sources,
 * covers, and the platform services the PC has.
 */
object SharedScreensModule {

    fun install(
        dataDir: File,
        anime: DesktopAnimeDatabase,
        manga: DesktopMangaDatabase,
        extensions: ExtensionHost,
        covers: Covers,
    ) {
        SharedDesktop.dataDir = File(dataDir, "shared")

        Injekt.addSingleton<PreferenceStore>(FilePreferenceStore(File(dataDir, "settings/preferences.properties")))
        Injekt.addSingletonFactory { LibraryPreferences(Injekt.get()) }
        Injekt.addSingletonFactory { SourcePreferences(Injekt.get()) }
        Injekt.addSingletonFactory { eu.kanade.domain.extension.anime.interactor.GetAnimeExtensionSources(Injekt.get()) }
        Injekt.addSingletonFactory { eu.kanade.domain.source.anime.interactor.ToggleAnimeSource(Injekt.get()) }
        Injekt.addSingletonFactory { eu.kanade.domain.source.anime.interactor.ToggleAnimeIncognito(Injekt.get()) }
        Injekt.addSingletonFactory { UiPreferences(Injekt.get()) }

        // Anime
        Injekt.addSingleton<AnimeRepository>(AnimeRepositoryImpl(anime.handler))
        Injekt.addSingleton<AnimeCategoryRepository>(AnimeCategoryRepositoryImpl(anime.handler))
        Injekt.addSingleton<AnimeTrackRepository>(AnimeTrackRepositoryImpl(anime.handler))
        Injekt.addSingleton<EpisodeRepository>(EpisodeRepositoryImpl(anime.handler))
        Injekt.addSingleton<AnimeHistoryRepository>(AnimeHistoryRepositoryImpl(anime.handler))
        Injekt.addSingleton<AnimeSourceManager>(DesktopAnimeSourceManager(extensions))
        Injekt.addSingleton<tachiyomi.domain.source.anime.repository.AnimeSourceRepository>(
            tachiyomi.data.source.anime.AnimeSourceRepositoryImpl(Injekt.get(), anime.handler),
        )
        Injekt.addSingletonFactory { tachiyomi.domain.source.anime.interactor.GetRemoteAnime(Injekt.get()) }
        // No global incognito mode on the PC: only the extensions marked incognito.
        Injekt.addSingleton<eu.kanade.tachiyomi.ui.browse.anime.source.browse.AnimeSourceIncognito>(
            eu.kanade.tachiyomi.ui.browse.anime.source.browse.AnimeSourceIncognito { sourceId ->
                val pkg = extensions.installed.value.firstOrNull { ext -> ext.sources.any { it.id == sourceId } }?.pkgName
                pkg != null && pkg in Injekt.get<SourcePreferences>().incognitoAnimeExtensions().get()
            },
        )
        Injekt.addSingleton<eu.kanade.tachiyomi.extension.anime.AnimeExtensionPlatform>(DesktopAnimeExtensionPlatform(extensions))
        Injekt.addSingleton<mihon.domain.extension.anime.repository.AnimeExtensionStoreRepository>(DesktopAnimeExtensionStores(extensions))
        Injekt.addSingletonFactory { mihon.domain.extension.anime.interactor.GetAnimeExtensionStores(Injekt.get()) }
        Injekt.addSingletonFactory { eu.kanade.domain.extension.anime.interactor.GetAnimeExtensionLanguages(Injekt.get(), Injekt.get()) }
        Injekt.addSingletonFactory { eu.kanade.domain.source.interactor.ToggleLanguage(Injekt.get()) }
        Injekt.addSingletonFactory { mihon.domain.extension.anime.interactor.AddAnimeExtensionStore(Injekt.get()) }
        Injekt.addSingletonFactory { mihon.domain.extension.anime.interactor.RemoveAnimeExtensionStore(Injekt.get()) }
        Injekt.addSingletonFactory { mihon.domain.extension.anime.interactor.UpdateAnimeExtensionStores(Injekt.get()) }
        Injekt.addSingletonFactory { GetAnime(Injekt.get()) }
        Injekt.addSingletonFactory { GetLibraryAnime(Injekt.get()) }
        Injekt.addSingletonFactory { GetVisibleAnimeCategories(Injekt.get()) }
        Injekt.addSingletonFactory { GetTracksPerAnime(Injekt.get()) }
        Injekt.addSingletonFactory { GetEpisodesByAnimeId(Injekt.get()) }
        Injekt.addSingletonFactory { GetNextEpisodes(Injekt.get(), Injekt.get(), Injekt.get()) }
        Injekt.addSingletonFactory { SetAnimeCategories(Injekt.get()) }
        Injekt.addSingletonFactory { SetAnimeDisplayMode(Injekt.get()) }
        Injekt.addSingletonFactory { SetSortModeForAnimeCategory(Injekt.get(), Injekt.get()) }
        Injekt.addSingleton<AnimeLibraryPlatform>(DesktopAnimeLibraryPlatform(Injekt.get(), Injekt.get()))

        // Work page
        Injekt.addSingletonFactory { PlayerPreferences(Injekt.get()) }
        Injekt.addSingletonFactory { GesturePreferences(Injekt.get()) }
        Injekt.addSingleton<AnimeRelationRepository>(AnimeRelationRepositoryImpl(anime.handler))
        Injekt.addSingletonFactory { GetAnimeWithEpisodesAndSeasons(Injekt.get(), Injekt.get()) }
        Injekt.addSingletonFactory { GetDuplicateLibraryAnime(Injekt.get()) }
        Injekt.addSingletonFactory { GetAnimeFavorites(Injekt.get()) }
        Injekt.addSingletonFactory { SetAnimeEpisodeFlags(Injekt.get()) }
        Injekt.addSingletonFactory { SetAnimeDefaultEpisodeFlags(Injekt.get(), Injekt.get(), Injekt.get()) }
        Injekt.addSingletonFactory { SetAnimeSeasonFlags(Injekt.get()) }
        Injekt.addSingletonFactory { SetAnimeDefaultSeasonFlags(Injekt.get(), Injekt.get(), Injekt.get()) }
        Injekt.addSingletonFactory { GetRelatedAnime(Injekt.get()) }
        Injekt.addSingletonFactory { UpdateEpisode(Injekt.get()) }
        Injekt.addSingletonFactory { GetAnimeCategories(Injekt.get()) }
        Injekt.addSingletonFactory { SetAnimeViewerFlags(Injekt.get()) }
        Injekt.addSingleton<AnimeEntryPlatform>(DesktopAnimeEntryPlatform(Injekt.get(), Injekt.get(), AnimeLibrary.on(anime.driver)))

        // Manga
        Injekt.addSingleton<MangaRepository>(MangaRepositoryImpl(manga.handler))
        Injekt.addSingleton<MangaCategoryRepository>(MangaCategoryRepositoryImpl(manga.handler))
        Injekt.addSingleton<MangaTrackRepository>(MangaTrackRepositoryImpl(manga.handler))
        Injekt.addSingleton<ChapterRepository>(ChapterRepositoryImpl(manga.handler))
        Injekt.addSingleton<MangaHistoryRepository>(MangaHistoryRepositoryImpl(manga.handler))
        Injekt.addSingleton<MangaSourceManager>(DesktopMangaSourceManager())
        Injekt.addSingletonFactory { GetManga(Injekt.get()) }
        Injekt.addSingletonFactory { GetLibraryManga(Injekt.get()) }
        Injekt.addSingletonFactory { GetVisibleMangaCategories(Injekt.get()) }
        Injekt.addSingletonFactory { GetTracksPerManga(Injekt.get()) }
        Injekt.addSingletonFactory { GetChaptersByMangaId(Injekt.get()) }
        Injekt.addSingletonFactory { GetNextChapters(Injekt.get(), Injekt.get(), Injekt.get()) }
        Injekt.addSingletonFactory { SetMangaCategories(Injekt.get()) }
        Injekt.addSingletonFactory { SetMangaDisplayMode(Injekt.get()) }
        Injekt.addSingletonFactory { SetSortModeForMangaCategory(Injekt.get(), Injekt.get()) }
        Injekt.addSingleton<MangaLibraryPlatform>(DesktopMangaLibraryPlatform(Injekt.get(), Injekt.get()))

        // Multi-source works (catalog works played through every extension), as on Android.
        Injekt.addSingleton(MultiSourceWorkStore(FilePreferenceStore(File(dataDir, "settings/multi_source_works.properties"))))
        Injekt.addSingleton(MultiSourceMappingStore(FilePreferenceStore(File(dataDir, "settings/multi_source_mappings.properties"))))
        Injekt.addSingleton<MultiSourceMedia>(DesktopMultiSourceMedia())
        Injekt.addSingleton<eu.kanade.tachiyomi.ui.browse.catalog.CatalogExtraSources>(eu.kanade.tachiyomi.ui.browse.catalog.CatalogExtraSources.None)
        Injekt.addSingletonFactory { NetworkToLocalAnime(Injekt.get(), Injekt.get()) }
        Injekt.addSingletonFactory { MultiSourceWorkOpener(Injekt.get(), Injekt.get()) }

        // Shared services
        Injekt.addSingleton<LibraryPlatform>(DesktopLibraryPlatform())
        Injekt.addSingleton(
            CollectionMetadataManager(File(dataDir, "collections")) {
                // The Telegram import does not exist on the PC: no Telegram collection to dress.
                error("No Telegram banner on desktop")
            },
        )
        Injekt.addSingleton<DesktopImageLoader>(DesktopImages(covers, extensions))
    }
}

/** Covers through the source's own client (Referer and headers), banners from disk or the web. */
private class DesktopImages(private val covers: Covers, private val extensions: ExtensionHost) : DesktopImageLoader {
    override suspend fun load(model: Any): ImageBitmap? = when (model) {
        is AnimeCover -> model.url?.takeIf { it.isNotBlank() }?.let { covers.load(extensions.source(model.sourceId), it) }
        is MangaCover -> model.url?.takeIf { it.isNotBlank() }?.let { covers.load(null, it) }
        is File -> model.takeIf { it.isFile }?.readBytes()?.let(::decodeImage)
        is String -> when {
            model.startsWith("http://") || model.startsWith("https://") -> covers.load(null, model)
            File(model).isFile -> decodeImage(File(model).readBytes())
            else -> null
        }
        else -> null
    }
}

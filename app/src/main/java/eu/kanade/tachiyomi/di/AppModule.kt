package eu.kanade.tachiyomi.di
import eu.kanade.tachiyomi.data.social.android.AndroidLibraryWorks
import eu.kanade.tachiyomi.data.social.android.AndroidSocialNotifier
import eu.kanade.tachiyomi.data.social.platform.LibraryWorks
import eu.kanade.tachiyomi.data.social.platform.SocialNotifier
import android.app.Application
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import aniyomi.core.common.torrent.TorrentServerApi
import aniyomi.core.common.torrent.TorrentServerUtils
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import data.History
import data.Mangas
import dataanime.Animehistory
import dataanime.Animes
import dataanime.Episodes
import eu.kanade.domain.track.anime.store.DelayedAnimeTrackingStore
import eu.kanade.domain.track.manga.store.DelayedMangaTrackingStore
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.cache.AnimeBackgroundCache
import eu.kanade.tachiyomi.data.cache.AnimeCoverCache
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.cache.MangaCoverCache
import eu.kanade.tachiyomi.data.collection.CollectionBootstrap
import eu.kanade.tachiyomi.data.collection.CollectionMetadataManager
import eu.kanade.tachiyomi.data.social.friends.SocialFriendRemover
import eu.kanade.tachiyomi.data.social.friends.SocialInviteMonitor
import eu.kanade.tachiyomi.data.social.matrix.sync.SocialNotificationCursor
import eu.kanade.tachiyomi.data.social.matrix.profile.SocialOwnProfile
import eu.kanade.tachiyomi.data.social.matrix.sync.SocialMessageNotifier
import eu.kanade.tachiyomi.data.social.matrix.sync.SocialLiveListener
import eu.kanade.tachiyomi.data.social.activity.SocialActivityService
import eu.kanade.tachiyomi.data.social.matrix.inbox.SocialInbox
import eu.kanade.tachiyomi.data.social.matrix.push.SocialPushManager
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadProvider
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadProvider
import eu.kanade.tachiyomi.data.multisource.MultiSourceMappingStore
import eu.kanade.tachiyomi.data.multisource.MultiSourceMangaWorkOpener
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkOpener
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkStore
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.RustMatrixClientFactory
import eu.kanade.tachiyomi.data.social.matrix.SocialCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.SocialThreadRepository
import eu.kanade.tachiyomi.data.social.matrix.catalog.HomeSocialThreadCatalog
import eu.kanade.tachiyomi.data.social.matrix.catalog.SocialThreadCatalog
import eu.kanade.tachiyomi.data.social.matrix.command.RustCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.directory.RustSocialUserDirectory
import eu.kanade.tachiyomi.data.social.matrix.directory.SocialUserDirectory
import eu.kanade.tachiyomi.data.social.friends.PersistentSocialFriendStore
import eu.kanade.tachiyomi.data.social.friends.RustSocialFriendInviteAccepter
import eu.kanade.tachiyomi.data.social.friends.SocialFriendInviteAccepter
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.matrix.media.RustSocialAvatarLoader
import eu.kanade.tachiyomi.data.social.matrix.media.SocialAvatarLoader
import eu.kanade.tachiyomi.data.social.matrix.profile.RustSocialProfileEditor
import eu.kanade.tachiyomi.data.social.matrix.profile.SocialProfileEditor
import eu.kanade.tachiyomi.data.social.matrix.push.PushRegistrar
import eu.kanade.tachiyomi.data.social.matrix.push.RustPushRegistrar
import eu.kanade.tachiyomi.data.social.matrix.room.InMemoryRoomBindingStore
import eu.kanade.tachiyomi.data.social.matrix.room.PersistentRoomBindingStore
import eu.kanade.tachiyomi.data.social.matrix.room.MatrixRoomTransport
import eu.kanade.tachiyomi.data.social.matrix.room.RustMatrixRoomTransport
import eu.kanade.tachiyomi.data.social.matrix.room.SocialRoomService
import eu.kanade.tachiyomi.data.social.matrix.room.HomeBackedSocialRoomService
import eu.kanade.tachiyomi.data.social.home.HomeRoomService
import eu.kanade.tachiyomi.data.social.home.HomeThreads
import eu.kanade.tachiyomi.data.social.matrix.room.RoomBindingStore
import eu.kanade.tachiyomi.data.social.matrix.session.InMemorySessionCredentialStore
import eu.kanade.tachiyomi.data.social.matrix.session.LocalSocialAccountDataCleaner
import eu.kanade.tachiyomi.data.social.matrix.session.PersistentSessionCredentialStore
import eu.kanade.tachiyomi.data.social.matrix.MatrixStoreKeyProvider
import eu.kanade.tachiyomi.data.social.matrix.session.RustMatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.session.RustSessionDelegate
import eu.kanade.tachiyomi.data.social.matrix.timeline.ProjectingMomentRepository
import eu.kanade.tachiyomi.data.social.matrix.timeline.RustThreadTimelineSource
import java.util.Locale
import eu.kanade.tachiyomi.data.telegram.TelegramPreferences
import eu.kanade.tachiyomi.data.telegram.index.TelegramIndexManager
import eu.kanade.tachiyomi.data.telegram.index.TelegramIndexStore
import eu.kanade.tachiyomi.data.telegram.index.TelegramLibraryImporter
import eu.kanade.tachiyomi.data.telegram.index.TelegramWorkOverrideStore
import eu.kanade.tachiyomi.data.telegram.index.TelegramWorkResolver
import eu.kanade.tachiyomi.data.telegram.saved.TelegramSavedWorkManager
import eu.kanade.tachiyomi.data.telegram.saved.TelegramSavedWorkStore
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramAuthManager
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramChannelScraper
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramDownloader
import eu.kanade.tachiyomi.data.telegram.tdlib.TelegramSessionStorage
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.anime.AndroidAnimeSourceManager
import eu.kanade.tachiyomi.source.manga.AndroidMangaSourceManager
import eu.kanade.tachiyomi.ui.player.ExternalIntents
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import nl.adaptivity.xmlutil.XmlDeclMode.Charset
import nl.adaptivity.xmlutil.core.XmlVersion
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.common.storage.AndroidStorageFolderProvider
import tachiyomi.data.AnimeUpdateStrategyColumnAdapter
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.MangaUpdateStrategyColumnAdapter
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.handlers.anime.AndroidAnimeDatabaseHandler
import tachiyomi.data.handlers.anime.AnimeDatabaseHandler
import tachiyomi.data.handlers.manga.AndroidMangaDatabaseHandler
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.mi.data.AnimeDatabase
import tachiyomi.source.local.entries.anime.LocalAnimeFetchTypeManager
import tachiyomi.source.local.image.anime.LocalAnimeBackgroundManager
import tachiyomi.source.local.image.anime.LocalAnimeCoverManager
import tachiyomi.source.local.image.anime.LocalEpisodeThumbnailManager
import tachiyomi.source.local.image.manga.LocalMangaCoverManager
import tachiyomi.source.local.io.anime.LocalAnimeSourceFileSystem
import tachiyomi.source.local.io.manga.LocalMangaSourceFileSystem
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import eu.kanade.tachiyomi.platform.AndroidAppDirectories
import eu.kanade.tachiyomi.platform.AndroidKeyValueStores
import shiro.platform.AppDirectories
import shiro.platform.KeyValueStores
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.api.get

class AppModule(val app: Application) : InjektModule {

    override fun InjektRegistrar.registerInjectables() {
        addSingleton(app)
        addSingleton<KeyValueStores>(AndroidKeyValueStores(app))
        addSingleton<AppDirectories>(AndroidAppDirectories(app))

        val sqlDriverManga = AndroidSqliteDriver(
            schema = Database.Schema,
            context = app,
            name = "tachiyomi.db",
            factory = if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Support database inspector in Android Studio
                FrameworkSQLiteOpenHelperFactory()
            } else {
                RequerySQLiteOpenHelperFactory()
            },
            callback = object : AndroidSqliteDriver.Callback(Database.Schema) {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    setPragma(db, "foreign_keys = ON")
                    setPragma(db, "journal_mode = WAL")
                    setPragma(db, "synchronous = NORMAL")
                }
                private fun setPragma(db: SupportSQLiteDatabase, pragma: String) {
                    val cursor = db.query("PRAGMA $pragma")
                    cursor.moveToFirst()
                    cursor.close()
                }
            },
        )

        val sqlDriverAnime = AndroidSqliteDriver(
            schema = AnimeDatabase.Schema,
            context = app,
            name = "tachiyomi.animedb",
            factory = if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Support database inspector in Android Studio
                FrameworkSQLiteOpenHelperFactory()
            } else {
                RequerySQLiteOpenHelperFactory()
            },
            callback = object : AndroidSqliteDriver.Callback(AnimeDatabase.Schema) {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    setPragma(db, "foreign_keys = ON")
                    setPragma(db, "journal_mode = WAL")
                    setPragma(db, "synchronous = NORMAL")
                }
                private fun setPragma(db: SupportSQLiteDatabase, pragma: String) {
                    val cursor = db.query("PRAGMA $pragma")
                    cursor.moveToFirst()
                    cursor.close()
                }
            },
        )

        addSingletonFactory {
            Database(
                driver = sqlDriverManga,
                historyAdapter = History.Adapter(
                    last_readAdapter = DateColumnAdapter,
                ),
                mangasAdapter = Mangas.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
                ),
            )
        }

        addSingletonFactory {
            AnimeDatabase(
                driver = sqlDriverAnime,
                animehistoryAdapter = Animehistory.Adapter(
                    last_seenAdapter = DateColumnAdapter,
                ),
                animesAdapter = Animes.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = AnimeUpdateStrategyColumnAdapter,
                    fetch_typeAdapter = FetchTypeColumnAdapter,
                    memoAdapter = MemoColumnAdapter,
                ),
                episodesAdapter = Episodes.Adapter(
                    memoAdapter = MemoColumnAdapter,
                ),
            )
        }

        addSingletonFactory<MangaDatabaseHandler> {
            AndroidMangaDatabaseHandler(
                get(),
                sqlDriverManga,
            )
        }

        addSingletonFactory<AnimeDatabaseHandler> {
            AndroidAnimeDatabaseHandler(
                get(),
                sqlDriverAnime,
            )
        }

        addSingletonFactory {
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            }
        }
        addSingletonFactory {
            XML {
                defaultPolicy {
                    ignoreUnknownChildren()
                }
                autoPolymorphic = true
                xmlDeclMode = Charset
                indent = 2
                xmlVersion = XmlVersion.XML10
            }
        }
        addSingletonFactory<ProtoBuf> {
            ProtoBuf
        }

        addSingletonFactory { ChapterCache(app, get()) }

        addSingletonFactory { MangaCoverCache(app) }
        addSingletonFactory { AnimeCoverCache(app) }
        addSingletonFactory { AnimeBackgroundCache(app) }

        addSingletonFactory { NetworkHelper(app, get()) }
        addSingletonFactory { JavaScriptEngine(app) }

        addSingletonFactory<MangaSourceManager> { AndroidMangaSourceManager(app, get(), get()) }
        addSingletonFactory<AnimeSourceManager> { AndroidAnimeSourceManager(app, get(), get()) }

        addSingletonFactory { MangaExtensionManager(app) }
        addSingletonFactory { AnimeExtensionManager(app) }
        addSingletonFactory<eu.kanade.tachiyomi.extension.anime.AnimeExtensionPlatform> {
            eu.kanade.tachiyomi.extension.anime.AndroidAnimeExtensionPlatform()
        }

        addSingletonFactory { MangaDownloadProvider(app) }
        addSingletonFactory { MangaDownloadManager(app) }
        addSingletonFactory { MangaDownloadCache(app) }

        addSingletonFactory { AnimeDownloadProvider(app) }
        addSingletonFactory { AnimeDownloadManager(app) }
        addSingletonFactory { AnimeDownloadCache(app) }

        addSingletonFactory { TrackerManager(app) }
        addSingletonFactory { DelayedAnimeTrackingStore(app) }
        addSingletonFactory { DelayedMangaTrackingStore(app) }

        addSingletonFactory { ImageSaver(app) }

        addSingletonFactory { AndroidStorageFolderProvider(app) }

        addSingletonFactory { LocalMangaSourceFileSystem(get()) }
        addSingletonFactory { LocalMangaCoverManager(app, get()) }

        addSingletonFactory { LocalAnimeSourceFileSystem(get()) }
        addSingletonFactory { LocalAnimeBackgroundManager(app, get()) }
        addSingletonFactory { LocalAnimeCoverManager(app, get()) }
        addSingletonFactory { LocalAnimeFetchTypeManager(app, get()) }
        addSingletonFactory { LocalEpisodeThumbnailManager(app, get()) }

        addSingletonFactory { StorageManager(app, get()) }

        addSingletonFactory { ExternalIntents() }

        addSingletonFactory { TorrentServerApi(get(), get()) }
        addSingletonFactory { TorrentServerUtils(get(), get()) } // Telegram TDLib
        addSingletonFactory { TelegramSessionStorage(app) }
        addSingletonFactory { TelegramPreferences(app) }
        addSingletonFactory {
            CollectionMetadataManager(app.filesDir) { app.resources.openRawResource(eu.kanade.tachiyomi.R.drawable.telegram_baniere) }
        }
        addSingletonFactory { CollectionBootstrap() }
        addSingletonFactory<eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryPlatform> {
            eu.kanade.tachiyomi.ui.library.anime.AndroidAnimeLibraryPlatform()
        }
        addSingletonFactory<eu.kanade.tachiyomi.ui.library.manga.MangaLibraryPlatform> {
            eu.kanade.tachiyomi.ui.library.manga.AndroidMangaLibraryPlatform()
        }
        addSingletonFactory<eu.kanade.presentation.library.LibraryPlatform> {
            eu.kanade.tachiyomi.ui.library.AndroidLibraryPlatform()
        }
        addSingletonFactory { TelegramAuthManager(app, get()) }
        addSingletonFactory { TelegramChannelScraper(get()) }
        addSingletonFactory { TelegramDownloader(get()) }
        addSingletonFactory { TelegramIndexStore(app) }
        addSingletonFactory { TelegramWorkOverrideStore(app) }
        addSingletonFactory { TelegramSavedWorkStore(app) }
        addSingletonFactory { TelegramWorkResolver(get(), get()) }
        addSingletonFactory { TelegramIndexManager(get(), get(), get(), get()) }
        addSingletonFactory { TelegramLibraryImporter(get()) }
        addSingletonFactory { TelegramSavedWorkManager(get(), get(), get(), get()) }

        // Same shared preferences files as before the stores moved to shared-features.
        addSingletonFactory {
            MultiSourceWorkStore(
                tachiyomi.core.common.preference.AndroidPreferenceStore(
                    app,
                    app.getSharedPreferences("multi_source_works", android.content.Context.MODE_PRIVATE),
                ),
            )
        }
        addSingletonFactory {
            MultiSourceMappingStore(
                tachiyomi.core.common.preference.AndroidPreferenceStore(
                    app,
                    app.getSharedPreferences("multi_source_mappings", android.content.Context.MODE_PRIVATE),
                ),
            )
        }
        addSingletonFactory<eu.kanade.tachiyomi.ui.browse.catalog.CatalogExtraSources> {
            eu.kanade.tachiyomi.ui.browse.catalog.TelegramCatalogSources()
        }
        addSingletonFactory<eu.kanade.tachiyomi.ui.entries.anime.AnimeEntryPlatform> {
            eu.kanade.tachiyomi.ui.entries.anime.AndroidAnimeEntryPlatform()
        }
        addSingletonFactory<eu.kanade.tachiyomi.data.multisource.MultiSourceMedia> {
            eu.kanade.tachiyomi.data.multisource.AndroidMultiSourceMedia()
        }
        addSingletonFactory { eu.kanade.tachiyomi.data.multisource.MultiSourceMangaMapper() }
        addSingletonFactory { eu.kanade.tachiyomi.data.multisource.MultiSourceDownloadChoiceStore(app) }
        addSingletonFactory { MultiSourceWorkOpener(get(), get()) }
        addSingletonFactory { MultiSourceMangaWorkOpener(get(), get()) }

        // P2-10b - Social Matrix layer
        addSingletonFactory { MatrixStoreKeyProvider(app) }
        addSingletonFactory { RustMatrixClientFactory(get<AppDirectories>(), get<MatrixStoreKeyProvider>()) }
        addSingletonFactory<SocialNotifier> { AndroidSocialNotifier(app) }
        addSingletonFactory<LibraryWorks> { AndroidLibraryWorks(get(), get(), get()) }
        val matrixCredentialStore = PersistentSessionCredentialStore(get<AppDirectories>())
        addSingletonFactory { RustSessionDelegate(get(), matrixCredentialStore) }
        addSingletonFactory {
            eu.kanade.tachiyomi.data.social.matrix.media.SocialMediaLoader(get<MatrixSessionManager>(), get<AppDirectories>())
        }
        addSingletonFactory<MatrixSessionManager> {
            RustMatrixSessionManager(
                delegate = get<RustSessionDelegate>(),
                credentialStore = matrixCredentialStore,
                accountDataCleaner = LocalSocialAccountDataCleaner(
                    friendStore = get<SocialFriendStore>(),
                    roomBindingStore = get<RoomBindingStore>(),
                ),
            )
        }
        addSingletonFactory<RoomBindingStore> { PersistentRoomBindingStore(get<AppDirectories>()) }
        addSingletonFactory<SocialThreadCatalog> {
            val delegate = get<RustSessionDelegate>()
            HomeSocialThreadCatalog(
                homes = get<HomeRoomService>(),
                threads = get<HomeThreads>(),
                clientProvider = { delegate.clientOrNull() },
            )
        }
        addSingletonFactory { eu.kanade.tachiyomi.data.social.home.ThreadSubscriptions(get<KeyValueStores>()) }
        addSingletonFactory<SocialFriendStore> {
            PersistentSocialFriendStore(get<AppDirectories>())
        }
        addSingletonFactory<SocialFriendInviteAccepter> {
            val delegate = get<RustSessionDelegate>()
            RustSocialFriendInviteAccepter(
                clientProvider = { delegate.clientOrNull() },
                friends = get<SocialFriendStore>(),
            )
        }
        addSingletonFactory<SocialAvatarLoader> {
            val delegate = get<RustSessionDelegate>()
            RustSocialAvatarLoader(clientProvider = { delegate.clientOrNull() })
        }
        addSingletonFactory {
            val delegate = get<RustSessionDelegate>()
            val session = get<MatrixSessionManager>()
            eu.kanade.tachiyomi.data.social.matrix.session.SessionHealthChecker(
                clientProvider = { delegate.clientOrNull() },
                selfMxid = { (session.state.value as? eu.kanade.tachiyomi.data.social.matrix.SocialSessionState.Authenticated)?.account?.userId },
            )
        }
        addSingletonFactory<SocialProfileEditor> {
            val delegate = get<RustSessionDelegate>()
            RustSocialProfileEditor(clientProvider = { delegate.clientOrNull() })
        }
        addSingletonFactory<SocialUserDirectory> {
            val delegate = get<RustSessionDelegate>()
            RustSocialUserDirectory(clientProvider = { delegate.clientOrNull() })
        }
        addSingletonFactory<MatrixRoomTransport> {
            val delegate = get<RustSessionDelegate>()
            RustMatrixRoomTransport(clientProvider = { delegate.clientOrNull() })
        }
        addSingletonFactory {
            HomeRoomService(
                stores = get<KeyValueStores>(),
                session = get<MatrixSessionManager>(),
                transport = get<MatrixRoomTransport>(),
                friends = get<SocialFriendStore>(),
                bindings = get<RoomBindingStore>(),
            )
        }
        addSingletonFactory {
            HomeThreads(
                session = get<MatrixSessionManager>(),
                homes = get<HomeRoomService>(),
                bindings = get<RoomBindingStore>(),
                transport = get<MatrixRoomTransport>(),
            )
        }
        addSingletonFactory {
            eu.kanade.tachiyomi.data.social.home.LibraryRoomService(
                stores = get<KeyValueStores>(),
                session = get<MatrixSessionManager>(),
                homes = get<HomeRoomService>(),
                friends = get<SocialFriendStore>(),
                dispatcher = get<SocialCommandDispatcher>(),
                transport = get<MatrixRoomTransport>(),
                library = get<LibraryWorks>(),
            )
        }
        addSingletonFactory<SocialRoomService> {
            HomeBackedSocialRoomService(
                homes = get<HomeRoomService>(),
                threads = get<HomeThreads>(),
                bindings = get<RoomBindingStore>(),
                session = get<MatrixSessionManager>(),
            )
        }
        addSingletonFactory {
            eu.kanade.tachiyomi.data.social.matrix.room.RoomSourceReader(matrixCredentialStore, get<NetworkHelper>().client)
        }
        addSingletonFactory { SocialNotificationCursor(get<KeyValueStores>()) }
        addSingletonFactory { SocialOwnProfile(get<MatrixSessionManager>(), get<SocialAvatarLoader>()) }
        addSingletonFactory { SocialFriendRemover(get<MatrixSessionManager>(), get<SocialFriendStore>()) }
        addSingletonFactory {
            SocialMessageNotifier(
                get<SocialNotifier>(),
                get<KeyValueStores>(),
                get<SocialNotificationCursor>(),
                get<SocialAvatarLoader>(),
                get<eu.kanade.tachiyomi.data.social.home.ThreadSubscriptions>(),
            )
        }
        addSingletonFactory { SocialPushManager(app, get<MatrixSessionManager>(), get<PushRegistrar>()) }
        addSingletonFactory {
            SocialActivityService(
                stores = get<KeyValueStores>(),
                dirs = get<AppDirectories>(),
                notifier = get<SocialNotifier>(),
                session = get<MatrixSessionManager>(),
                transport = get<MatrixRoomTransport>(),
                friends = get<SocialFriendStore>(),
                library = get<LibraryWorks>(),
                cursor = get<SocialNotificationCursor>(),
                avatarLoader = get<SocialAvatarLoader>(),
            )
        }
        addSingletonFactory {
            eu.kanade.tachiyomi.data.social.story.SocialStoryService(
                stores = get<KeyValueStores>(),
                session = get<MatrixSessionManager>(),
                transport = get<MatrixRoomTransport>(),
                friends = get<SocialFriendStore>(),
                dispatcher = get<SocialCommandDispatcher>(),
                mediaLoader = get(),
            )
        }
        addSingletonFactory {
            eu.kanade.tachiyomi.data.social.status.SocialStatusService(
                stores = get<KeyValueStores>(),
                session = get<MatrixSessionManager>(),
                credentials = matrixCredentialStore,
                client = get<NetworkHelper>().client,
                stories = get<eu.kanade.tachiyomi.data.social.story.SocialStoryService>(),
                friends = get<SocialFriendStore>(),
            )
        }
        addSingletonFactory {
            eu.kanade.tachiyomi.data.social.matrix.sync.SocialStoryNotifier(
                get<SocialNotifier>(),
                get<SocialNotificationCursor>(),
                get<SocialAvatarLoader>(),
                get<SocialFriendStore>(),
            )
        }
        addSingletonFactory {
            SocialLiveListener(
                get<MatrixSessionManager>(),
                get<SocialInviteMonitor>(),
                get<SocialMessageNotifier>(),
                get<SocialActivityService>(),
                get<eu.kanade.tachiyomi.data.social.matrix.sync.SocialStoryNotifier>(),
                get<HomeRoomService>(),
                get<eu.kanade.tachiyomi.data.social.home.LibraryRoomService>(),
            )
        }
        addSingletonFactory { SocialInbox(get<MatrixSessionManager>()) }
        addSingletonFactory {
            val delegate = get<RustSessionDelegate>()
            eu.kanade.tachiyomi.data.social.matrix.recovery.SocialRecovery(clientProvider = { delegate.clientOrNull() })
        }
        addSingletonFactory {
            SocialInviteMonitor(
                stores = get<KeyValueStores>(),
                notifier = get<SocialNotifier>(),
                accepter = get<SocialFriendInviteAccepter>(),
                friends = get<SocialFriendStore>(),
                roomService = get<SocialRoomService>(),
                session = get<MatrixSessionManager>(),
                avatarLoader = get<SocialAvatarLoader>(),
            )
        }
        addSingletonFactory<SocialThreadRepository> {
            ProjectingMomentRepository(
                source = RustThreadTimelineSource(get<RustSessionDelegate>()),
                bindings = get<RoomBindingStore>(),
            )
        }
        addSingletonFactory<SocialCommandDispatcher> {
            val delegate = get<RustSessionDelegate>()
            RustCommandDispatcher(
                clientProvider = { delegate.clientOrNull() },
                bindings = get<RoomBindingStore>(),
                roomTransport = get<MatrixRoomTransport>(),
            )
        }
        addSingletonFactory<PushRegistrar> {
            val delegate = get<RustSessionDelegate>()
            RustPushRegistrar(
                clientProvider = { delegate.clientOrNull() },
                appId = BuildConfig.APPLICATION_ID,
                deviceDisplayName = Build.MODEL ?: "Android",
                lang = Locale.getDefault().language,
            )
        }

        // Asynchronously init expensive components for a faster cold start
        ContextCompat.getMainExecutor(app).execute {
            get<NetworkHelper>()

            get<MangaSourceManager>()
            get<AnimeSourceManager>()

            get<Database>()
            get<AnimeDatabase>()

            get<MangaDownloadManager>()
            get<AnimeDownloadManager>()
        }
    }
}

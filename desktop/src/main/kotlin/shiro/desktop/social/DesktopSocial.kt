package shiro.desktop.social

import eu.kanade.tachiyomi.data.social.activity.SocialActivityService
import eu.kanade.tachiyomi.data.social.friends.PersistentSocialFriendStore
import eu.kanade.tachiyomi.data.social.friends.RustSocialFriendInviteAccepter
import eu.kanade.tachiyomi.data.social.friends.SocialFriendRemover
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.friends.SocialInviteMonitor
import eu.kanade.tachiyomi.data.social.home.HomeRoomService
import eu.kanade.tachiyomi.data.social.home.HomeThreads
import eu.kanade.tachiyomi.data.social.home.LibraryRoomService
import eu.kanade.tachiyomi.data.social.home.ThreadSubscriptions
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.RustMatrixClientFactory
import eu.kanade.tachiyomi.data.social.matrix.SocialCommand
import eu.kanade.tachiyomi.data.social.matrix.SocialCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.SocialThreadRepository
import eu.kanade.tachiyomi.data.social.matrix.command.RustCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.directory.RustSocialUserDirectory
import eu.kanade.tachiyomi.data.social.matrix.directory.SocialUserDirectory
import eu.kanade.tachiyomi.data.social.matrix.inbox.SocialInbox
import eu.kanade.tachiyomi.data.social.matrix.media.RustSocialAvatarLoader
import eu.kanade.tachiyomi.data.social.matrix.media.SocialAvatarLoader
import eu.kanade.tachiyomi.data.social.matrix.media.SocialMediaLoader
import eu.kanade.tachiyomi.data.social.matrix.profile.RustSocialProfileEditor
import eu.kanade.tachiyomi.data.social.matrix.profile.SocialOwnProfile
import eu.kanade.tachiyomi.data.social.matrix.profile.SocialProfileEditor
import eu.kanade.tachiyomi.data.social.matrix.room.HomeBackedSocialRoomService
import eu.kanade.tachiyomi.data.social.matrix.room.MatrixRoomTransport
import eu.kanade.tachiyomi.data.social.matrix.room.PersistentRoomBindingStore
import eu.kanade.tachiyomi.data.social.matrix.room.RoomBindingStore
import eu.kanade.tachiyomi.data.social.matrix.room.RustMatrixRoomTransport
import eu.kanade.tachiyomi.data.social.matrix.room.SocialRoomService
import eu.kanade.tachiyomi.data.social.matrix.session.LocalSocialAccountDataCleaner
import eu.kanade.tachiyomi.data.social.matrix.session.MatrixSessionBootstrap
import eu.kanade.tachiyomi.data.social.matrix.session.PersistentSessionCredentialStore
import eu.kanade.tachiyomi.data.social.matrix.session.RustMatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.session.RustSessionDelegate
import eu.kanade.tachiyomi.data.social.matrix.sync.SocialLiveListener
import eu.kanade.tachiyomi.data.social.matrix.sync.SocialMessageNotifier
import eu.kanade.tachiyomi.data.social.matrix.sync.SocialNotificationCursor
import eu.kanade.tachiyomi.data.social.matrix.sync.SocialStoryNotifier
import eu.kanade.tachiyomi.data.social.matrix.timeline.ProjectingMomentRepository
import eu.kanade.tachiyomi.data.social.matrix.timeline.RustThreadTimelineSource
import eu.kanade.tachiyomi.data.social.status.SocialStatusService
import eu.kanade.tachiyomi.data.social.story.SocialStoryService
import eu.kanade.tachiyomi.data.social.platform.LibraryWorks
import eu.kanade.tachiyomi.data.social.platform.SocialNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.matrix.rustcomponents.sdk.RoomListServiceState
import org.matrix.rustcomponents.sdk.RoomListServiceStateListener
import shiro.desktop.platform.DesktopMatrixStoreKeys
import shiro.platform.AppDirectories
import shiro.platform.KeyValueStores
import shiro.platform.LogPriority
import shiro.platform.logcat
import java.io.File

/**
 * The social graph of the desktop app, built by hand: the same objects and the same wiring
 * as the Android AppModule, with the desktop platform pieces in place of the Android ones.
 */
class DesktopSocial(
    val dirs: AppDirectories,
    val stores: KeyValueStores,
    val notifier: SocialNotifier,
    val library: LibraryWorks,
) {
    val oauthReceiver = LoopbackOAuthReceiver()

    val http: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(File(dirs.cacheDir, "http"), 32L * 1024 * 1024))
        .build()

    private val clientFactory = RustMatrixClientFactory(dirs, DesktopMatrixStoreKeys(dirs.dataDir))
    val credentials = PersistentSessionCredentialStore(dirs)

    /** Each browser sign-in gets a fresh loopback server; its URL is the redirect. */
    val delegate = RustSessionDelegate(clientFactory, credentials, oauthRedirectUri = { oauthReceiver.start() })

    val friends: SocialFriendStore = PersistentSocialFriendStore(dirs)
    val bindings: RoomBindingStore = PersistentRoomBindingStore(dirs)

    val session: MatrixSessionManager = RustMatrixSessionManager(
        delegate = delegate,
        credentialStore = credentials,
        accountDataCleaner = LocalSocialAccountDataCleaner(friendStore = friends, roomBindingStore = bindings),
    )

    private val clientProvider = { delegate.clientOrNull() }

    val avatars: SocialAvatarLoader = RustSocialAvatarLoader(clientProvider = clientProvider)
    val profileEditor: SocialProfileEditor = RustSocialProfileEditor(clientProvider = clientProvider)
    val directory: SocialUserDirectory = RustSocialUserDirectory(clientProvider = clientProvider)
    val transport: MatrixRoomTransport = RustMatrixRoomTransport(clientProvider = clientProvider)
    val inviteAccepter = RustSocialFriendInviteAccepter(clientProvider = clientProvider, friends = friends)
    val dispatcher: SocialCommandDispatcher = RustCommandDispatcher(
        clientProvider = clientProvider,
        bindings = bindings,
        roomTransport = transport,
    )
    val timelines: SocialThreadRepository = ProjectingMomentRepository(
        source = RustThreadTimelineSource(delegate),
        bindings = bindings,
    )
    val media = SocialMediaLoader(session, dirs)
    val subscriptions = ThreadSubscriptions(stores)
    val cursor = SocialNotificationCursor(stores)

    val homes = HomeRoomService(
        stores = stores,
        session = session,
        transport = transport,
        friends = friends,
        bindings = bindings,
    )
    val threads = HomeThreads(session = session, homes = homes, bindings = bindings, transport = transport)
    val libraryRooms = LibraryRoomService(
        stores = stores,
        session = session,
        homes = homes,
        friends = friends,
        dispatcher = dispatcher,
        transport = transport,
        library = library,
    )
    val rooms: SocialRoomService = HomeBackedSocialRoomService(
        homes = homes,
        threads = threads,
        bindings = bindings,
        session = session,
    )
    val ownProfile = SocialOwnProfile(session, avatars)
    val friendRemover = SocialFriendRemover(session, friends)
    val inbox = SocialInbox(session)
    val recovery = eu.kanade.tachiyomi.data.social.matrix.recovery.SocialRecovery(clientProvider = clientProvider)

    val activity = SocialActivityService(
        stores = stores,
        dirs = dirs,
        notifier = notifier,
        session = session,
        transport = transport,
        friends = friends,
        library = library,
        cursor = cursor,
        avatarLoader = avatars,
    )
    val stories = SocialStoryService(
        stores = stores,
        session = session,
        transport = transport,
        friends = friends,
        dispatcher = dispatcher,
        mediaLoader = media,
    )
    val status = SocialStatusService(
        stores = stores,
        session = session,
        credentials = credentials,
        client = http,
        stories = stories,
        friends = friends,
    )
    val invites = SocialInviteMonitor(
        stores = stores,
        notifier = notifier,
        accepter = inviteAccepter,
        friends = friends,
        roomService = rooms,
        session = session,
        avatarLoader = avatars,
    )
    private val messageNotifier = SocialMessageNotifier(notifier, stores, cursor, avatars, subscriptions)
    private val storyNotifier = SocialStoryNotifier(notifier, cursor, avatars, friends)
    private val live = SocialLiveListener(session, invites, messageNotifier, activity, storyNotifier, homes, libraryRooms)

    /**
     * Same start as the Android MainActivity: restore the saved session, then on every sign-in
     * start the live listeners. Before that, the first sync must be in, otherwise the rooms
     * look missing and the user's home room would be created a second time.
     */
    private val _restoring = kotlinx.coroutines.flow.MutableStateFlow(true)

    /** True while the saved session is read at launch: the window waits instead of showing the sign-in. */
    val restoring: kotlinx.coroutines.flow.StateFlow<Boolean> = _restoring

    /** Lives as long as the app: a sign-in started here is not cancelled when the screen changes. */
    lateinit var scope: CoroutineScope
        private set

    fun start(scope: CoroutineScope) {
        this.scope = scope
        scope.launch {
            runCatching { MatrixSessionBootstrap.ensureRestored(session) }
                .onFailure { logcat(LogPriority.WARN, it) { "session restore failed" } }
            _restoring.value = false
        }
        scope.launch {
            var startedFor: String? = null
            session.state.collect { state ->
                val self = (state as? SocialSessionState.Authenticated)?.account?.userId
                if (self == null) {
                    startedFor = null
                    return@collect
                }
                if (self == startedFor) return@collect
                startedFor = self
                launch { onSignedIn(self) }
            }
        }
    }

    private suspend fun onSignedIn(self: String) {
        val synced = awaitFirstSync()
        logcat(LogPriority.INFO) { "first sync ${if (synced) "done" else "not done after the wait"}" }
        delegate.clientOrNull()?.let { client ->
            runCatching { FriendRecovery.recover(client, self, friends) }
                .onFailure { logcat(LogPriority.WARN, it) { "friend recovery failed" } }
        }
        runCatching { recovery.watch() }
        live.start()
        stories.start()
        runCatching { invites.refresh() }
        runCatching { inbox.refresh() }
    }

    /** True once the room list has finished its first sync; false after [timeoutMs]. */
    private suspend fun awaitFirstSync(timeoutMs: Long = 90_000): Boolean = withTimeoutOrNull(timeoutMs) {
        var service = session.roomListServiceOrNull()
        while (service == null) {
            delay(250)
            service = session.roomListServiceOrNull()
        }
        callbackFlow {
            val handle = service.state(
                object : RoomListServiceStateListener {
                    override fun onUpdate(state: RoomListServiceState) {
                        trySend(state)
                    }
                },
            )
            awaitClose { handle.cancel() }
        }.first { it == RoomListServiceState.RUNNING }
        true
    } ?: false

    suspend fun signOut() {
        session.logout()
    }
}

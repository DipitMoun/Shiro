package eu.kanade.tachiyomi.ui.social

import eu.kanade.tachiyomi.data.social.matrix.SocialRoomKey
import eu.kanade.tachiyomi.data.social.identity.EpisodeKey
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.MomentAnchor
import eu.kanade.tachiyomi.data.social.matrix.MomentClient
import eu.kanade.tachiyomi.data.social.matrix.MomentEpisode
import eu.kanade.tachiyomi.data.social.matrix.MomentPayload
import eu.kanade.tachiyomi.data.social.matrix.MomentSource
import eu.kanade.tachiyomi.data.social.matrix.MomentWork
import eu.kanade.tachiyomi.data.social.matrix.SocialCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.SocialError
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.SocialThreadRepository
import eu.kanade.tachiyomi.data.social.matrix.ThreadRef
import eu.kanade.tachiyomi.data.social.friends.SocialFriendInviteAccepter
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.matrix.catalog.SocialThreadCatalog
import eu.kanade.tachiyomi.data.social.matrix.media.SocialAvatarLoader
import eu.kanade.tachiyomi.data.social.matrix.push.PushRegistrar
import eu.kanade.tachiyomi.data.social.matrix.room.SocialRoomService
import eu.kanade.tachiyomi.ui.social.overlay.SocialOverlayController
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import org.matrix.rustcomponents.sdk.ReceiptType
import org.matrix.rustcomponents.sdk.TypingNotificationsListener

/**
 * Work-level chat: one Matrix room per user + work, one thread per episode.
 *
 * The model opens only the user's thread and switches it when the episode rail
 * changes. Timeline state is cached by the repository, so navigation does not
 * restart the conversation from an empty list.
 */
class SocialChatScreenModel(
    private val roomService: SocialRoomService = Injekt.get(),
    private val session: MatrixSessionManager = Injekt.get(),
    timelineRepo: SocialThreadRepository = Injekt.get(),
    dispatcher: SocialCommandDispatcher = Injekt.get(),
    push: PushRegistrar = Injekt.get(),
    private val catalog: SocialThreadCatalog = Injekt.get(),
    private val avatarLoader: SocialAvatarLoader = Injekt.get(),
    private val friendStore: SocialFriendStore = Injekt.get(),
    private val inviteAccepter: SocialFriendInviteAccepter = Injekt.get(),
    private val subscriptions: eu.kanade.tachiyomi.data.social.home.ThreadSubscriptions = Injekt.get(),
    private val library: eu.kanade.tachiyomi.data.social.home.LibraryRoomService = Injekt.get(),
) : ScreenModel {

    private val controller = SocialOverlayController(
        session = session,
        timelineRepo = timelineRepo,
        dispatcher = dispatcher,
        push = push,
        scope = screenModelScope,
    )

    val state = controller.state

    private val _friends = MutableStateFlow<List<SocialChatFriend>>(emptyList())
    val friends: StateFlow<List<SocialChatFriend>> = _friends.asStateFlow()

    private val _selfAvatar = MutableStateFlow<ByteArray?>(null)
    val selfAvatar: StateFlow<ByteArray?> = _selfAvatar.asStateFlow()

    private val _typing = MutableStateFlow<List<String>>(emptyList())

    /** Mxids currently typing in the open room (never includes the user). */
    val typing: StateFlow<List<String>> = _typing.asStateFlow()

    private var typingHandle: org.matrix.rustcomponents.sdk.TaskHandle? = null
    private var typingRoomId: String? = null
    private var typingStopJob: Job? = null
    private var lastReadEventId: String? = null
    private var lastTypingSentAt = 0L

    /** The threads found for the open work (own and friends), with where each one lives. */
    private val threadInfo = mutableMapOf<ThreadRef, eu.kanade.tachiyomi.data.social.matrix.catalog.DiscoveredThread>()
    private var selfMxid: String? = null

    init {
        controller.connect()
        screenModelScope.launch {
            if (session.state.value is SocialSessionState.Unauthenticated) {
                controller.restore()
            }
            _selfAvatar.value = avatarLoader.loadOwnAvatar()
            inviteAccepter.acceptInvitesFromFriends()
        }
    }

    /**
     * Opens the chat of a work: the thread of the work in the user's home room and in the rooms of
     * the friends who have one. The user's own thread is created on the first message, not on open.
     */
    fun selectWork(
        context: SocialChatContext,
        selfMxid: String,
        selfDisplayName: String?,
    ) {
        this.selfMxid = selfMxid
        screenModelScope.launch {
            controller.prepareWork()
            runCatching { inviteAccepter.acceptInvitesFromFriends() }
            reloadThreads(context, selfMxid)
        }
    }

    /** The own thread posted from this screen, kept while the discovery does not return it yet. */
    private var ownFallback: eu.kanade.tachiyomi.data.social.matrix.catalog.DiscoveredThread? = null

    private suspend fun reloadThreads(context: SocialChatContext, selfMxid: String) {
        var discovered = (catalog.discover(context.work, EpisodeKey.MAIN, selfMxid) as? SocialResult.Success)
            ?.value.orEmpty()
        val pending = ownFallback
        if (pending != null && pending.ref.workId == context.work.id && discovered.none { it.isOwn }) {
            discovered = discovered + pending
        }
        threadInfo.clear()
        discovered.forEach { threadInfo[it.ref] = it }
        val descriptors = discovered.map {
            eu.kanade.tachiyomi.ui.social.overlay.SocialThreadDescriptor(it.ref, it.displayName, it.isOwn)
        }
        // Opened from someone's room: that person's thread; otherwise the user's own, then the first.
        val selected = context.initialAuthorMxid?.let { author -> descriptors.firstOrNull { it.ref.authorMxid == author }?.ref }
            ?: descriptors.firstOrNull { it.isOwn }?.ref
            ?: descriptors.firstOrNull()?.ref
        controller.openDiscovered(descriptors, selected)
        refreshFriends(context, discovered)
    }

    /** Writes in the selected thread; with none yet, the user's own is opened first. */
    fun send(
        text: String,
        positions: List<Long>,
        episode: SocialChatEpisode,
        context: SocialChatContext,
        inReplyToEventId: String? = null,
        mentions: List<eu.kanade.tachiyomi.data.social.home.WorkMention> = emptyList(),
    ) {
        val body = text.trim()
        if (body.isEmpty() && positions.isEmpty()) return
        screenModelScope.launch {
            val target = sendTarget(context) ?: return@launch
            val present = eu.kanade.tachiyomi.data.social.home.WorkMentions.stillPresent(body, mentions)
            if (positions.isEmpty()) {
                controller.replyInThread(target.roomId, target.threadRootEventId, body, episode.number, present, inReplyToEventId)
            } else {
                controller.publishInThread(
                    target.roomId,
                    target.threadRootEventId,
                    buildMomentPayload(context = context, episode = episode, note = body, positions = positions),
                )
            }
            // Whoever writes in a thread is told about its next messages.
            subscriptions.subscribe(target.roomId, target.threadRootEventId)
        }
    }

    private suspend fun sendTarget(context: SocialChatContext): eu.kanade.tachiyomi.data.social.matrix.catalog.DiscoveredThread? {
        val self = selfMxid ?: return null
        controller.state.value.thread?.let { selected -> threadInfo[selected]?.let { return it } }
        val created = roomService.ensureThreadRoot(
            roomKey = SocialRoomKey(authorMxid = self, workId = context.work.id),
            episodeKey = "MAIN",
            workTitle = context.title,
            medium = if (context.medium == SocialChatMedium.MANGA) "manga" else "anime",
        )
        return when (created) {
            is SocialResult.Success -> {
                reloadThreads(context, self)
                threadInfo.values.firstOrNull { it.isOwn } ?: ownThreadJustCreated(self, context, created.value)?.also {
                    ownFallback = it
                    reloadThreads(context, self)
                }
            }
            is SocialResult.Failure -> {
                controller.reportError(created.error)
                null
            }
        }
    }

    /** The thread whose root was just posted, when the discovery has not given it back yet. */
    private fun ownThreadJustCreated(
        self: String,
        context: SocialChatContext,
        rootEventId: String,
    ): eu.kanade.tachiyomi.data.social.matrix.catalog.DiscoveredThread? {
        val roomId = Injekt.get<eu.kanade.tachiyomi.data.social.home.HomeRoomService>().homeRoomOf(self) ?: return null
        return eu.kanade.tachiyomi.data.social.matrix.catalog.DiscoveredThread(
            ref = ThreadRef(self, context.work.id, EpisodeKey.MAIN),
            displayName = null,
            avatarUrl = null,
            roomId = roomId,
            threadRootEventId = rootEventId,
            isOwn = true,
        )
    }

    /** Tells the room the user has read up to the newest message, so friends see it. */
    fun markRead(roomId: String, newestEventId: String) {
        if (newestEventId == lastReadEventId) return
        lastReadEventId = newestEventId
        screenModelScope.launch {
            runCatching { session.clientOrNull()?.getRoom(roomId)?.markAsRead(ReceiptType.READ) }
                .onFailure { logcat(LogPriority.WARN, it) { "markAsRead failed" } }
        }
    }

    /** Follows who is typing in [roomId]; replaces any earlier subscription. */
    fun watchTyping(roomId: String, selfMxid: String) {
        if (typingRoomId == roomId) return
        typingHandle?.cancel()
        typingRoomId = roomId
        _typing.value = emptyList()
        lastReadEventId = null
        val room = session.clientOrNull()?.getRoom(roomId) ?: return
        typingHandle = room.subscribeToTypingNotifications(
            object : TypingNotificationsListener {
                override fun call(typingUserIds: List<String>) {
                    _typing.value = typingUserIds.filter { it != selfMxid }
                }
            },
        )
    }

    /** Sends the typing notice; it is withdrawn by itself when the user stops. */
    fun notifyTyping(roomId: String, typing: Boolean) {
        typingStopJob?.cancel()
        val now = System.currentTimeMillis()
        // One notice every few seconds is enough while typing; a stop is always sent.
        if (!typing || now - lastTypingSentAt > TYPING_RESEND_MS) {
            lastTypingSentAt = if (typing) now else 0L
            screenModelScope.launch {
                runCatching { session.clientOrNull()?.getRoom(roomId)?.typingNotice(typing) }
            }
        }
        if (typing) {
            typingStopJob = screenModelScope.launch {
                kotlinx.coroutines.delay(TYPING_TIMEOUT_MS)
                runCatching { session.clientOrNull()?.getRoom(roomId)?.typingNotice(false) }
            }
        }
    }

    override fun onDispose() {
        typingHandle?.cancel()
        typingRoomId?.let { room ->
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching { session.clientOrNull()?.getRoom(room)?.typingNotice(false) }
            }
        }
        super.onDispose()
    }

    fun sendImage(
        image: PickedImage,
        caption: String,
        inReplyToEventId: String?,
    ) {
        screenModelScope.launch {
            controller.sendImage(
                bytes = image.bytes,
                filename = image.filename,
                mimeType = image.mimeType,
                width = image.width,
                height = image.height,
                caption = caption.trim().takeIf { it.isNotEmpty() },
                inReplyToEventId = inReplyToEventId,
            )
        }
    }

    fun react(eventId: String, key: String) {
        screenModelScope.launch { controller.react(eventId, key) }
    }

    /** Works to propose after a `#`: the user library and the friends. */
    fun suggest(query: String): List<eu.kanade.tachiyomi.data.social.home.WorkMention> = library.search(query)

    /** Switches the chat view to the thread [participant] has for this work. */
    fun selectSalon(participant: SocialChatFriend, context: SocialChatContext) {
        val ref = threadInfo.keys.firstOrNull { it.authorMxid == participant.mxid }
        if (ref != null) {
            controller.selectThread(ref)
        } else if (participant.mxid == selfMxid) {
            // No thread of your own for this work yet: the first message creates it.
            controller.openDiscovered(
                threadInfo.values.map {
                    eu.kanade.tachiyomi.ui.social.overlay.SocialThreadDescriptor(it.ref, it.displayName, it.isOwn)
                },
                null,
            )
        } else {
            controller.reportError(SocialError.Unknown("Pas encore de fil chez ${participant.name} pour cette œuvre"))
        }
    }

    /** Switches the chat view to the thread owned by [ref.authorMxid]. */
    fun selectThread(ref: ThreadRef) {
        logcat(LogPriority.ERROR) { "SWITCH model.selectThread: auteur=${ref.authorMxid}" }
        controller.selectThread(ref)
    }

    private suspend fun refreshFriends(
        context: SocialChatContext,
        discovered: List<eu.kanade.tachiyomi.data.social.matrix.catalog.DiscoveredThread>,
    ) {
        if (_selfAvatar.value == null) {
            _selfAvatar.value = avatarLoader.loadOwnAvatar()
        }
        _friends.value = friendStore.friends.value.map { record ->
            SocialChatFriend(
                mxid = record.mxid,
                name = record.displayName ?: record.mxid.substringBefore(':').removePrefix("@"),
                avatarBytes = avatarLoader.loadProfileAvatar(record.mxid),
                // A friend has a thread for this work when their home room holds one.
                hasRoom = discovered.any { it.ref.authorMxid == record.mxid },
            )
        }
    }

    private fun buildMomentPayload(
        context: SocialChatContext,
        episode: SocialChatEpisode,
        note: String,
        positions: List<Long>,
    ): MomentPayload {
        if (context.medium == SocialChatMedium.MANGA) {
            return MomentPayload(
                v = MomentPayload.PAGE_VERSION,
                work = MomentWork(
                    id = context.work.id.value,
                    ids = context.work.ids,
                    title = context.work.title,
                    format = "MANGA",
                ),
                episode = MomentEpisode(
                    key = episode.key.value,
                    number = episode.number,
                    kind = "regular",
                    numbering = "unknown",
                    title = episode.title,
                ),
                moments = positions
                    .map { it.toInt().coerceIn(1, 9999) }
                    .distinct()
                    .take(5)
                    .map { page -> MomentAnchor(page = page) },
                note = note.takeIf { it.isNotBlank() },
                source = MomentSource(key = context.work.id.value, kind = "reader"),
                capturedAt = Instant.now().toString(),
                client = MomentClient("Shiro", BuildConfig.VERSION_NAME),
            )
        }
        val durationMs = episode.durationSeconds.takeIf { it > 0L }?.times(1000L)
        return MomentPayload(
            v = MomentPayload.VERSION,
            work = MomentWork(
                id = context.work.id.value,
                ids = context.work.ids,
                title = context.work.title,
            ),
            episode = MomentEpisode(
                key = episode.key.value,
                number = episode.number,
                season = null,
                kind = "regular",
                numbering = "unknown",
                title = episode.title,
            ),
            moments = positions
                .distinct()
                .take(5)
                .map { positionMs ->
                    MomentAnchor(
                        positionMs = positionMs.coerceAtLeast(0L),
                        beforeMs = 15_000L,
                        afterMs = 15_000L,
                    )
                },
            note = note.takeIf { it.isNotBlank() },
            source = MomentSource(
                key = context.work.id.value,
                kind = "local",
                durationMs = durationMs,
            ),
            capturedAt = Instant.now().toString(),
            client = MomentClient("Shiro", BuildConfig.VERSION_NAME),
        )
    }

    private companion object {
        const val TYPING_TIMEOUT_MS = 5_000L
        const val TYPING_RESEND_MS = 3_000L
    }
}

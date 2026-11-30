package eu.kanade.tachiyomi.ui.social.home

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.social.friends.SocialFriendInviteAccepter
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.home.HomeThreads
import eu.kanade.tachiyomi.data.social.home.LibraryEntry
import eu.kanade.tachiyomi.data.social.home.LibraryRoomService
import eu.kanade.tachiyomi.data.social.home.WorkMention
import eu.kanade.tachiyomi.data.social.home.WorkMentions
import eu.kanade.tachiyomi.data.social.home.WorkThread
import eu.kanade.tachiyomi.data.social.identity.WorkIdentity
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.SocialCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.SocialThreadRepository
import eu.kanade.tachiyomi.data.social.matrix.media.SocialAvatarLoader
import eu.kanade.tachiyomi.data.social.matrix.push.PushRegistrar
import eu.kanade.tachiyomi.ui.social.PickedImage
import eu.kanade.tachiyomi.ui.social.SocialChatContext
import eu.kanade.tachiyomi.ui.social.SocialChatFriend
import eu.kanade.tachiyomi.ui.social.SocialChatMedium
import eu.kanade.tachiyomi.ui.social.overlay.SocialOverlayController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.matrix.rustcomponents.sdk.ReceiptType
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** A work thread of a home room, with what the library room says about the work (cover, kind). */
data class WorkThreadCard(val thread: WorkThread, val entry: LibraryEntry?) {
    val title: String get() = entry?.title ?: thread.title ?: thread.workId.value
}

class HomeRoomScreenModel(
    private val session: MatrixSessionManager = Injekt.get(),
    timelineRepo: SocialThreadRepository = Injekt.get(),
    dispatcher: SocialCommandDispatcher = Injekt.get(),
    push: PushRegistrar = Injekt.get(),
    private val threads: HomeThreads = Injekt.get(),
    private val library: LibraryRoomService = Injekt.get(),
    private val friendStore: SocialFriendStore = Injekt.get(),
    private val avatarLoader: SocialAvatarLoader = Injekt.get(),
    private val inviteAccepter: SocialFriendInviteAccepter = Injekt.get(),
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

    private val _threadCards = MutableStateFlow<List<WorkThreadCard>>(emptyList())
    val threadCards: StateFlow<List<WorkThreadCard>> = _threadCards.asStateFlow()

    private var openedRoomId: String? = null
    private var lastReadEventId: String? = null

    init {
        controller.connect()
        screenModelScope.launch {
            _selfAvatar.value = runCatching { avatarLoader.loadOwnAvatar() }.getOrNull()
            runCatching { inviteAccepter.acceptInvitesFromFriends() }
        }
    }

    fun open(roomId: String, ownerMxid: String, selfMxid: String) {
        if (openedRoomId == roomId) return
        openedRoomId = roomId
        controller.openRoom(roomId, ownerMxid)
        screenModelScope.launch {
            _friends.value = friendStore.friends.value.map { record ->
                SocialChatFriend(
                    mxid = record.mxid,
                    name = record.displayName ?: record.mxid.substringBefore(':').removePrefix("@"),
                    avatarBytes = runCatching { avatarLoader.loadProfileAvatar(record.mxid) }.getOrNull(),
                )
            } + listOfNotNull(
                ownerMxid.takeIf { owner -> owner != selfMxid && friendStore.friends.value.none { it.mxid == owner } }?.let {
                    SocialChatFriend(it, it.substringBefore(':').removePrefix("@"), null)
                },
            )
            loadThreads(ownerMxid)
        }
    }

    fun entryOf(workId: String): LibraryEntry? = library.entryFor(workId)

    fun reloadThreads(ownerMxid: String) {
        screenModelScope.launch { runCatching { loadThreads(ownerMxid) } }
    }

    /** The threads of the owner of this room, each with its cover from the library room. */
    private suspend fun loadThreads(ownerMxid: String) {
        runCatching { library.refreshFriends() }
        val list = threads.threadsOf(ownerMxid, maxAgeMs = 0)
        _threadCards.value = list.map { thread ->
            WorkThreadCard(thread, library.entryFor(thread.workId.value))
        }
    }

    /** What the chat of a work needs to open on the thread of [card]. */
    fun chatContextFor(card: WorkThreadCard): SocialChatContext {
        val entry = card.entry
        val workId = card.thread.workId
        return SocialChatContext(
            animeId = 0L,
            work = WorkIdentity(
                id = workId,
                ids = entry?.ids?.takeIf { it.isNotEmpty() } ?: mapOf(workId.scheme.wireName to workId.remoteId),
                title = card.title,
                source = entry?.source,
            ),
            title = card.title,
            posterUrl = entry?.coverUrl,
            episodes = emptyList(),
            // The thread of this person, not the user's own thread of the same work.
            initialAuthorMxid = card.thread.ownerMxid,
            medium = if (entry?.isManga == true) SocialChatMedium.MANGA else SocialChatMedium.ANIME,
        )
    }

    fun send(text: String, mentions: List<WorkMention>, inReplyToEventId: String? = null) {
        val body = text.trim()
        if (body.isEmpty()) return
        val present = WorkMentions.stillPresent(body, mentions)
        screenModelScope.launch { controller.reply(body, inReplyToEventId, present) }
    }

    fun redact(eventId: String) {
        screenModelScope.launch { controller.redact(eventId) }
    }

    fun sendImage(image: PickedImage) {
        screenModelScope.launch {
            controller.sendImage(
                bytes = image.bytes,
                filename = image.filename,
                mimeType = image.mimeType,
                width = image.width,
                height = image.height,
                caption = null,
                inReplyToEventId = null,
            )
        }
    }

    fun react(eventId: String, key: String) {
        screenModelScope.launch { controller.react(eventId, key) }
    }

    fun markRead(roomId: String, newestEventId: String) {
        if (newestEventId == lastReadEventId) return
        lastReadEventId = newestEventId
        screenModelScope.launch {
            runCatching { session.clientOrNull()?.getRoom(roomId)?.markAsRead(ReceiptType.READ) }
        }
    }

    /** Works to propose after a `#`: the user's library and the friends'. */
    fun suggest(query: String): List<WorkMention> = library.search(query)

    private val selfMxid: String?
        get() = (session.state.value as? SocialSessionState.Authenticated)?.account?.userId
}

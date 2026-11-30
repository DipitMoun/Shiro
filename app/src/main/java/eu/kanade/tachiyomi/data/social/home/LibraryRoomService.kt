package eu.kanade.tachiyomi.data.social.home

import android.content.Context
import androidx.core.content.edit
import eu.kanade.tachiyomi.data.multisource.MultiSourceWorkStore
import eu.kanade.tachiyomi.data.social.WorkSourceRef
import eu.kanade.tachiyomi.data.social.WorkSourceRefs
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.identity.WorkId
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.SocialCommand
import eu.kanade.tachiyomi.data.social.matrix.SocialCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.room.MatrixRoomTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import logcat.LogPriority
import org.matrix.rustcomponents.sdk.DateDividerMode
import org.matrix.rustcomponents.sdk.EventOrTransactionId
import org.matrix.rustcomponents.sdk.MessageType
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.TimelineConfiguration
import org.matrix.rustcomponents.sdk.TimelineDiff
import org.matrix.rustcomponents.sdk.TimelineFilter
import org.matrix.rustcomponents.sdk.TimelineFocus
import org.matrix.rustcomponents.sdk.TimelineItem
import org.matrix.rustcomponents.sdk.TimelineItemContent
import org.matrix.rustcomponents.sdk.TimelineListener
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.model.Manga
import uniffi.matrix_sdk_ui.TimelineReadReceiptTracking
import java.util.Collections

/** A work of the user's library, as shared in the library room, and whether it is hidden from friends. */
data class OwnLibraryEntry(val entry: LibraryEntry, val hidden: Boolean)

/**
 * The library room: what the user shares of their library, and what their friends share of theirs.
 * Each entry holds what is needed to find the exact work again, so a mention or a thread opens the
 * right work for anybody.
 */
class LibraryRoomService(
    context: Context,
    private val session: MatrixSessionManager,
    private val homes: HomeRoomService,
    private val friends: SocialFriendStore,
    private val dispatcher: SocialCommandDispatcher,
    private val transport: MatrixRoomTransport,
    private val getLibraryAnime: GetLibraryAnime,
    private val getLibraryManga: GetLibraryManga,
    private val multiSourceWorks: MultiSourceWorkStore,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("social_library", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val syncMutex = Mutex()
    private val readMutex = Mutex()

    private val _own = MutableStateFlow<List<OwnLibraryEntry>>(emptyList())

    /** The user's library as it is shared, hidden entries included (so they can be shown again). */
    val own: StateFlow<List<OwnLibraryEntry>> = _own.asStateFlow()

    private val _friendEntries = MutableStateFlow<Map<String, List<LibraryEntry>>>(emptyMap())

    /** What each friend shares (friend mxid to entries), kept on the phone between launches. */
    val friendEntries: StateFlow<Map<String, List<LibraryEntry>>> = _friendEntries.asStateFlow()

    @Volatile private var startedFor: String? = null

    @Synchronized
    fun start() {
        val self = selfMxid() ?: run {
            logcat(LogPriority.INFO) { "library room: no session yet" }
            return
        }
        if (startedFor == self) return
        startedFor = self
        _friendEntries.value = loadFriendCache(self)
        scope.launch {
            combine(
                getLibraryAnime.subscribe().map { list -> list.map { it.anime }.distinctBy { it.id } },
                getLibraryManga.subscribe().map { list -> list.map { it.manga }.distinctBy { it.id } },
            ) { anime, manga -> anime.map(::entryOf) + manga.map(::entryOf) }
                .collect { entries ->
                    // The list is known at once; publishing to the room can take its time.
                    _own.value = entries.map { OwnLibraryEntry(it, it.workId in hiddenOf(self)) }
                    logcat(LogPriority.INFO) { "library room: ${entries.size} works in the library" }
                    runCatching { sync(self, entries) }
                        .onFailure { logcat(LogPriority.WARN, it) { "library room sync failed" } }
                }
        }
        scope.launch {
            runCatching { refreshFriends() }
                .onFailure { logcat(LogPriority.WARN, it) { "friend libraries read failed" } }
        }
    }

    /** Hides a work from the friends (its entry is removed from the room) or shows it again. */
    suspend fun setHidden(workId: String, hidden: Boolean) {
        val self = selfMxid() ?: return
        val set = hiddenOf(self).toMutableSet()
        if (hidden) set += workId else set -= workId
        prefs.edit { putStringSet(KEY_HIDDEN + self, set) }
        val current = _own.value.map { it.entry }
        sync(self, current)
    }

    /** Works of the user and of the friends whose title contains [query]. */
    fun search(query: String, limit: Int = 8): List<WorkMention> {
        val q = query.trim().lowercase()
        val own = _own.value.filter { !it.hidden }.map { it.entry }
        val friends = _friendEntries.value.values.flatten()
        return (own + friends)
            .asSequence()
            .filter { q.isEmpty() || it.title.lowercase().contains(q) }
            .distinctBy { it.workId }
            .sortedWith(compareByDescending<LibraryEntry> { it.title.lowercase().startsWith(q) }.thenBy { it.title.length })
            .take(limit)
            .map { it.toMention() }
            .toList()
    }

    /** The entry of a work, from the user's library or a friend one. */
    fun entryFor(workId: String): LibraryEntry? =
        _own.value.firstOrNull { it.entry.workId == workId }?.entry
            ?: _friendEntries.value.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.workId == workId } }

    /** Reads the library room of every friend. */
    suspend fun refreshFriends() = readMutex.withLock {
        val self = selfMxid() ?: return@withLock
        homes.refresh()
        val client = session.clientOrNull() ?: return@withLock
        val next = _friendEntries.value.toMutableMap()
        for (friend in friends.friends.value) {
            val roomId = homes.libraryRoomOf(friend.mxid)
            if (roomId == null) {
                logcat(LogPriority.INFO) { "library room: no library room known for ${friend.mxid}" }
                continue
            }
            val room = runCatching { client.getRoom(roomId) }.getOrNull()
            if (room == null) {
                logcat(LogPriority.INFO) { "library room: ${friend.mxid} room $roomId is not in the client" }
                continue
            }
            val read = readEntries(room, friend.mxid)
            logcat(LogPriority.INFO) { "library room: read ${friend.mxid} room $roomId -> ${read?.size ?: "unreadable"} works" }
            next[friend.mxid] = read ?: continue
        }
        _friendEntries.value = next
        saveFriendCache(self, next)
    }

    // ------------------------------------------------------------------ own library

    private suspend fun sync(self: String, entries: List<LibraryEntry>): Unit = syncMutex.withLock {
        val hidden = hiddenOf(self)
        _own.value = entries.map { OwnLibraryEntry(it, it.workId in hidden) }
        val roomId = homes.ownLibraryRoomId()
        logcat(LogPriority.INFO) { "library room: own room ${roomId ?: "missing"}, ${entries.size} works to share" }
        if (roomId == null) {
            // The room is not there yet (first launch): come back when it is.
            scope.launch {
                delay(RETRY_NO_ROOM_MS)
                runCatching { sync(self, entries) }
            }
            return@withLock
        }
        val published = publishedOf(self).toMutableMap()
        val wanted = entries.filter { it.workId !in hidden }.associateBy { it.workId }

        // What left the library (or was hidden) is removed from the room.
        for ((workId, eventId) in published.toMap()) {
            if (workId in wanted) continue
            val result = dispatcher.execute(SocialCommand.RedactInRoom(roomId, eventId, "removed"))
            if (result is SocialResult.Success) published.remove(workId)
        }
        // What is new is published, a few at a time so a big library does not flood the room.
        var sent = 0
        for ((workId, entry) in wanted) {
            if (workId in published) continue
            if (sent >= BATCH) break
            val result = transport.sendMessage(roomId, LibraryEntryCodec.content(entry))
            if (result is SocialResult.Success) published[workId] = result.value
            sent++
            delay(PUBLISH_GAP_MS)
        }
        savePublished(self, published)
        if (wanted.keys.any { it !in published }) {
            // More to publish: come back for the rest without waiting for another change.
            scope.launch {
                delay(RESUME_MS)
                runCatching { sync(self, entries) }
            }
        }
    }

    private fun entryOf(anime: Anime): LibraryEntry {
        val workId = WorkId.localStable(anime.source, anime.url)
        return LibraryEntry(
            kind = WorkSourceRef.ANIME,
            workId = workId.value,
            ids = mapOf("local" to workId.remoteId),
            title = anime.title,
            coverUrl = anime.thumbnailUrl?.takeIf { it.startsWith("http") },
            source = runCatching { WorkSourceRefs.forAnime(anime) }.getOrNull(),
            catalogId = catalogIdOf(anime.url),
            addedAt = anime.dateAdded,
        )
    }

    private fun entryOf(manga: Manga): LibraryEntry {
        val workId = WorkId.localStable(manga.source, manga.url)
        return LibraryEntry(
            kind = WorkSourceRef.MANGA,
            workId = workId.value,
            ids = mapOf("local" to workId.remoteId),
            title = manga.title,
            coverUrl = manga.thumbnailUrl?.takeIf { it.startsWith("http") },
            source = runCatching { WorkSourceRefs.forManga(manga) }.getOrNull(),
            catalogId = catalogIdOf(manga.url),
            addedAt = manga.dateAdded,
        )
    }

    /** A multi-source work keeps its catalogue entry (`anilist:123`) in its address. */
    private fun catalogIdOf(url: String): String? =
        runCatching { multiSourceWorks.get(url)?.id }.getOrNull()

    private fun hiddenOf(self: String): Set<String> = prefs.getStringSet(KEY_HIDDEN + self, emptySet()).orEmpty()

    private fun publishedOf(self: String): Map<String, String> =
        runCatching {
            json.decodeFromString<Map<String, String>>(prefs.getString(KEY_PUBLISHED + self, null) ?: "{}")
        }.getOrDefault(emptyMap())

    private fun savePublished(self: String, map: Map<String, String>) {
        prefs.edit { putString(KEY_PUBLISHED + self, json.encodeToString(kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), kotlinx.serialization.serializer<String>()), map)) }
    }

    // ------------------------------------------------------------------ friends

    /** All the entries of a library room, read through a short-lived timeline. Null when it cannot be read. */
    private suspend fun readEntries(room: Room, owner: String): List<LibraryEntry>? {
        val timeline = runCatching {
            room.timelineWithConfiguration(
                TimelineConfiguration(
                    focus = TimelineFocus.Live(hideThreadedEvents = false),
                    filter = TimelineFilter.All,
                    internalIdPrefix = "",
                    dateDividerMode = DateDividerMode.DAILY,
                    trackReadReceipts = TimelineReadReceiptTracking.DISABLED,
                    reportUtds = false,
                ),
            )
        }.getOrNull() ?: return null

        val items = Collections.synchronizedList(mutableListOf<TimelineItem>())
        var paginateFailure: String? = null
        val handle = timeline.addListener(
            object : TimelineListener {
                override fun onUpdate(diff: List<TimelineDiff>) {
                    diff.forEach { items += itemsOf(it) }
                }
            },
        )
        try {
            // SDK calls ignore cancellation: bound the wait, not the work.
            repeat(MAX_PAGES) {
                val reachedStart = withTimeoutOrNull(PAGE_TIMEOUT_MS) {
                    scope.async {
                        runCatching { timeline.paginateBackwards(PAGE.toUShort()) }
                            .onFailure { paginateFailure = "${it.javaClass.simpleName}: ${it.message}" }
                            .getOrDefault(true)
                    }.await()
                } ?: true.also { paginateFailure = paginateFailure ?: "timeout" }
                if (reachedStart) return@repeat
            }
            delay(SETTLE_MS)
        } finally {
            runCatching { handle.cancel() }
            runCatching { timeline.close() }
        }
        val seen = synchronized(items) { items.toList() }
        val verdicts = seen.groupingBy { verdictOf(it, owner) }.eachCount()
        logcat(LogPriority.INFO) { "library room: ${seen.size} timeline items for $owner, verdicts=$verdicts, paginate=${paginateFailure ?: "ok"}" }
        return seen
            .mapNotNull { toEntry(it, owner) }
            .distinctBy { it.workId }
    }

    private fun itemsOf(diff: TimelineDiff): List<TimelineItem> = when (diff) {
        is TimelineDiff.PushBack -> listOf(diff.value)
        is TimelineDiff.PushFront -> listOf(diff.value)
        is TimelineDiff.Insert -> listOf(diff.value)
        is TimelineDiff.Set -> listOf(diff.value)
        is TimelineDiff.Append -> diff.values
        is TimelineDiff.Reset -> diff.values
        else -> emptyList()
    }

    /** Why an item of the room does or does not give an entry (for the logs). */
    private fun verdictOf(item: TimelineItem, owner: String): String {
        val event = item.asEvent() ?: return "not-an-event"
        if (event.sender != owner) return "other-sender"
        val msgLike = event.content as? TimelineItemContent.MsgLike ?: return "content:${event.content::class.simpleName}"
        val message = msgLike.content.kind as? MsgLikeKind.Message ?: return "kind:${msgLike.content.kind::class.simpleName}"
        val other = message.content.msgType as? MessageType.Other ?: return "msgtype:${message.content.msgType::class.simpleName}"
        return if (LibraryEntryCodec.decode(other.msgtype, other.body) != null) "entry" else "undecodable:${other.msgtype}"
    }

    /** An entry counts only when its owner posted it: nobody else writes in a library room. */
    private fun toEntry(item: TimelineItem, owner: String): LibraryEntry? {
        val event = item.asEvent() ?: return null
        if (event.sender != owner) return null
        val msgLike = event.content as? TimelineItemContent.MsgLike ?: return null
        val message = msgLike.content.kind as? MsgLikeKind.Message ?: return null
        val other = message.content.msgType as? MessageType.Other ?: return null
        return LibraryEntryCodec.decode(other.msgtype, other.body)
    }

    private fun loadFriendCache(self: String): Map<String, List<LibraryEntry>> {
        val raw = prefs.getString(KEY_FRIENDS + self, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, List<LibraryEntry>>>(raw) }.getOrDefault(emptyMap())
    }

    private fun saveFriendCache(self: String, map: Map<String, List<LibraryEntry>>) {
        runCatching {
            prefs.edit { putString(KEY_FRIENDS + self, json.encodeToString(kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), kotlinx.serialization.builtins.ListSerializer(LibraryEntry.serializer())), map)) }
        }
    }

    private fun selfMxid(): String? = (session.state.value as? SocialSessionState.Authenticated)?.account?.userId

    private companion object {
        const val KEY_HIDDEN = "hidden_"
        const val KEY_PUBLISHED = "published2_"
        const val KEY_FRIENDS = "friends_"
        const val BATCH = 40
        const val PUBLISH_GAP_MS = 250L
        const val RESUME_MS = 8_000L
        const val RETRY_NO_ROOM_MS = 20_000L
        const val PAGE = 50
        const val MAX_PAGES = 12
        const val PAGE_TIMEOUT_MS = 8_000L
        const val SETTLE_MS = 400L
    }
}

/** The mention that points at this work. */
fun LibraryEntry.toMention() = WorkMention(
    workId = workId,
    title = title,
    kind = kind,
    coverUrl = coverUrl,
    source = source,
    catalogId = catalogId,
)

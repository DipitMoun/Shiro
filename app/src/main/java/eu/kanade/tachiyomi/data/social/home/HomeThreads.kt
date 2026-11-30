package eu.kanade.tachiyomi.data.social.home

import eu.kanade.tachiyomi.data.social.identity.EpisodeKey
import eu.kanade.tachiyomi.data.social.identity.WorkId
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.SocialError
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialRoomKey
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.SocialThreadKey
import eu.kanade.tachiyomi.data.social.matrix.room.MatrixRoomTransport
import eu.kanade.tachiyomi.data.social.matrix.room.RoomBindingStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.matrix.rustcomponents.sdk.DateDividerMode
import org.matrix.rustcomponents.sdk.EventOrTransactionId
import org.matrix.rustcomponents.sdk.TimelineConfiguration
import org.matrix.rustcomponents.sdk.TimelineDiff
import org.matrix.rustcomponents.sdk.TimelineFilter
import org.matrix.rustcomponents.sdk.TimelineFocus
import org.matrix.rustcomponents.sdk.TimelineItem
import org.matrix.rustcomponents.sdk.TimelineListener
import uniffi.matrix_sdk_ui.TimelineReadReceiptTracking
import java.util.Collections
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.TimelineItemContent
import tachiyomi.core.common.util.system.logcat
import java.util.concurrent.ConcurrentHashMap

/** The thread of one work in somebody's home room. */
data class WorkThread(
    val ownerMxid: String,
    val roomId: String,
    val workId: WorkId,
    val title: String?,
    val rootEventId: String,
    val replies: Int,
    val latestAtMillis: Long,
    /** When the root was posted. */
    val createdAtMillis: Long = latestAtMillis,
)

/**
 * The work threads of the home rooms: which works a person has a thread for, and the creation of
 * the user's own. Roots posted by anybody but the owner of the room are ignored, so nobody can open
 * a thread in a room that is not theirs.
 */
class HomeThreads(
    private val session: MatrixSessionManager,
    private val homes: HomeRoomService,
    private val bindings: RoomBindingStore,
    private val transport: MatrixRoomTransport,
) {

    private class Cached(val at: Long, val threads: List<WorkThread>)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val createLock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Roots posted by this device: known at once, before any list or timeline gives them back. */
    private val created = ConcurrentHashMap<String, WorkThread>()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Every work thread [owner] has, newest activity first. */
    suspend fun threadsOf(owner: String, maxAgeMs: Long = CACHE_MS): List<WorkThread> {
        val now = System.currentTimeMillis()
        cache[owner]?.takeIf { now - it.at < maxAgeMs }?.let { return it.threads }
        val roomId = homes.homeRoomOf(owner) ?: return emptyList()
        // The server's thread list is empty in practice for these encrypted rooms (it cannot see the
        // relations), so the roots are also read in the room itself, and the ones just posted count.
        val fromServer = readThreads(owner, roomId)
        val fromRoom = scanRoom(owner, roomId)
        if (fromServer == null && fromRoom == null) return cache[owner]?.threads.orEmpty()
        val mine = created.values.filter { it.ownerMxid == owner && it.roomId == roomId }
        val merged = (fromRoom.orEmpty() + fromServer.orEmpty() + mine)
            .groupBy { it.workId }
            .map { (_, same) ->
                val oldest = same.minByOrNull { it.createdAtMillis } ?: same.first()
                oldest.copy(
                    replies = same.maxOf { it.replies },
                    latestAtMillis = same.maxOf { it.latestAtMillis },
                )
            }
            .sortedByDescending { it.latestAtMillis }
        cache[owner] = Cached(now, merged)
        return merged
    }

    suspend fun find(owner: String, workId: WorkId): WorkThread? =
        threadsOf(owner).firstOrNull { it.workId == workId }

    fun invalidate(owner: String) {
        cache.remove(owner)
    }

    /** Makes the room and thread bindings the thread machinery resolves a [ThreadRef] with. */
    suspend fun bind(thread: WorkThread) {
        val roomKey = SocialRoomKey(thread.ownerMxid, thread.workId)
        bindings.bindRoom(roomKey, thread.roomId)
        bindings.bindThreadRoot(SocialThreadKey(roomKey, EpisodeKey.MAIN), thread.rootEventId)
    }

    /**
     * The user's thread for [workId], created (its root posted) when it does not exist yet. Only the
     * owner of a room posts a root: this is always the user's own home room.
     */
    suspend fun ensureOwnThread(workId: WorkId, title: String?, medium: String): SocialResult<WorkThread> = createLock.withLock {
        val self = (session.state.value as? SocialSessionState.Authenticated)?.account?.userId
            ?: return@withLock SocialResult.Failure(SocialError.Unknown("Non connecté"))
        find(self, workId)?.let {
            bind(it)
            return@withLock SocialResult.Success(it)
        }
        val roomId = homes.ensureOwnHomeRoom()
            ?: return@withLock SocialResult.Failure(SocialError.Unknown("Ton salon n'est pas encore prêt, réessaie dans un instant"))
        val sent = transport.sendMessage(roomId, WorkThreadRoot.content(title, workId, medium))
        if (sent is SocialResult.Failure) return@withLock sent
        val thread = WorkThread(
            ownerMxid = self,
            roomId = roomId,
            workId = workId,
            title = title,
            rootEventId = (sent as SocialResult.Success).value,
            replies = 0,
            latestAtMillis = System.currentTimeMillis(),
        )
        bind(thread)
        created[self + "|" + workId.value] = thread
        invalidate(self)
        SocialResult.Success(thread)
    }

    /**
     * The roots of the work threads in the room, read from its own timeline, and the number of
     * replies each one has. Null when the room could not be read.
     */
    private suspend fun scanRoom(owner: String, roomId: String): List<WorkThread>? {
        val client = session.clientOrNull() ?: return null
        val room = runCatching { client.getRoom(roomId) }.getOrNull() ?: return null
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
        val collected = Collections.synchronizedList(mutableListOf<TimelineItem>())
        val handle = timeline.addListener(
            object : TimelineListener {
                override fun onUpdate(diff: List<TimelineDiff>) {
                    diff.forEach { collected += itemsOf(it) }
                }
            },
        )
        try {
            val paging = scope.async { runCatching { timeline.paginateBackwards(SCAN_EVENTS.toUShort()) } }
            withTimeoutOrNull(SCAN_TIMEOUT_MS) { paging.await() }
            delay(SCAN_SETTLE_MS)
        } finally {
            runCatching { handle.cancel() }
            runCatching { timeline.close() }
        }
        val events = synchronized(collected) { collected.toList() }.mapNotNull { it.asEvent() }.distinctBy {
            (it.eventOrTransactionId as? EventOrTransactionId.EventId)?.eventId ?: it.hashCode().toString()
        }
        val repliesByRoot = mutableMapOf<String, Int>()
        val lastByRoot = mutableMapOf<String, Long>()
        for (event in events) {
            val relation = relationOf(event) ?: continue
            repliesByRoot[relation] = (repliesByRoot[relation] ?: 0) + 1
            lastByRoot[relation] = maxOf(lastByRoot[relation] ?: 0L, runCatching { event.timestamp.toLong() }.getOrDefault(0L))
        }
        return events.mapNotNull { event ->
            if (event.sender != owner) return@mapNotNull null
            val eventId = (event.eventOrTransactionId as? EventOrTransactionId.EventId)?.eventId ?: return@mapNotNull null
            val message = ((event.content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)
                ?: return@mapNotNull null
            val body = message.content.body
            val workId = WorkThreadRoot.workIdOf(body) ?: return@mapNotNull null
            val posted = runCatching { event.timestamp.toLong() }.getOrDefault(0L)
            WorkThread(
                ownerMxid = owner,
                roomId = roomId,
                workId = workId,
                title = WorkThreadRoot.titleOf(body),
                rootEventId = eventId,
                replies = repliesByRoot[eventId] ?: 0,
                latestAtMillis = maxOf(posted, lastByRoot[eventId] ?: 0L),
                createdAtMillis = posted,
            )
        }
    }

    /** The root a message answers in a thread, read from its raw event. Null for any other message. */
    private fun relationOf(event: org.matrix.rustcomponents.sdk.EventTimelineItem): String? = runCatching {
        val raw = event.lazyProvider.latestJson() ?: return null
        val relation = json.parseToJsonElement(raw).jsonObject["content"]?.jsonObject?.get("m.relates_to")?.jsonObject
        relation?.takeIf { it["rel_type"]?.jsonPrimitive?.contentOrNull == "m.thread" }
            ?.get("event_id")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    private fun itemsOf(diff: TimelineDiff): List<TimelineItem> = when (diff) {
        is TimelineDiff.PushBack -> listOf(diff.value)
        is TimelineDiff.PushFront -> listOf(diff.value)
        is TimelineDiff.Insert -> listOf(diff.value)
        is TimelineDiff.Set -> listOf(diff.value)
        is TimelineDiff.Append -> diff.values
        is TimelineDiff.Reset -> diff.values
        else -> emptyList()
    }

    private suspend fun readThreads(owner: String, roomId: String): List<WorkThread>? {
        val client = session.clientOrNull() ?: return null
        val room = runCatching { client.getRoom(roomId) }.getOrNull() ?: return null
        val service = try {
            room.threadListService()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "threadListService failed" }
            return null
        }
        return try {
            // The list comes page by page: ask until nothing new arrives (a person has few threads).
            var seen = -1
            repeat(MAX_PAGES) {
                val before = service.items().size
                if (before == seen) return@repeat
                seen = before
                service.paginate()
            }
            service.items().mapNotNull { item ->
                val root = item.rootEvent
                if (root.sender != owner) return@mapNotNull null
                val message = ((root.content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)
                    ?: return@mapNotNull null
                val body = message.content.body
                val workId = WorkThreadRoot.workIdOf(body) ?: return@mapNotNull null
                WorkThread(
                    ownerMxid = owner,
                    roomId = roomId,
                    workId = workId,
                    title = WorkThreadRoot.titleOf(body),
                    rootEventId = root.eventId,
                    replies = runCatching { item.numReplies.toInt() }.getOrDefault(0),
                    latestAtMillis = runCatching { (item.latestEvent ?: root).timestamp.toLong() }.getOrDefault(0L),
                    createdAtMillis = runCatching { root.timestamp.toLong() }.getOrDefault(0L),
                )
            }
                // A second root for the same work (two devices): the oldest one stays.
                .groupBy { it.workId }
                .map { (_, same) -> same.minByOrNull { it.createdAtMillis } ?: same.first() }
                .sortedByDescending { it.latestAtMillis }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "thread list failed" }
            null
        } finally {
            runCatching { service.close() }
        }
    }

    private companion object {
        const val CACHE_MS = 30_000L
        const val MAX_PAGES = 6
        const val SCAN_EVENTS = 100
        const val SCAN_TIMEOUT_MS = 6_000L
        const val SCAN_SETTLE_MS = 300L
    }
}

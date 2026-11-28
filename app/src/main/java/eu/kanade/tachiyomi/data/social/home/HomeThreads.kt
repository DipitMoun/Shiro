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

    /** Every work thread [owner] has, newest activity first. */
    suspend fun threadsOf(owner: String, maxAgeMs: Long = CACHE_MS): List<WorkThread> {
        val now = System.currentTimeMillis()
        cache[owner]?.takeIf { now - it.at < maxAgeMs }?.let { return it.threads }
        val roomId = homes.homeRoomOf(owner) ?: return emptyList()
        val read = readThreads(owner, roomId) ?: return cache[owner]?.threads.orEmpty()
        cache[owner] = Cached(now, read)
        return read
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
        invalidate(self)
        SocialResult.Success(thread)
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
    }
}

package eu.kanade.tachiyomi.data.social.matrix.catalog

import eu.kanade.tachiyomi.data.social.identity.EpisodeKey
import eu.kanade.tachiyomi.data.social.identity.WorkIdentity
import eu.kanade.tachiyomi.data.social.matrix.AuthFailureReason
import eu.kanade.tachiyomi.data.social.matrix.SocialError
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.ThreadRef
import eu.kanade.tachiyomi.data.social.home.HomeRoomService
import eu.kanade.tachiyomi.data.social.home.HomeThreads
import eu.kanade.tachiyomi.data.social.home.HomeTopics
import kotlinx.coroutines.CancellationException
import org.matrix.rustcomponents.sdk.Client

/** One author thread that the current account can read for a work + episode. */
data class DiscoveredThread(
    val ref: ThreadRef,
    val displayName: String?,
    val avatarUrl: String?,
    val roomId: String,
    val threadRootEventId: String,
    val isOwn: Boolean,
)

/**
 * Read-side discovery of author threads for the current work + episode.
 *
 * The overlay needs to show every friend room the user has joined, not only the
 * locally bootstrapped personal room. Implementations resolve the room/thread
 * bindings before returning, so [ThreadRef] stays usable by the existing
 * [eu.kanade.tachiyomi.data.social.matrix.SocialThreadRepository].
 */

/** One author work room, as discovered for the friend library (V2.1). */
data class AuthorRoom(
    val roomId: String,
    val roomName: String,
    val workId: eu.kanade.tachiyomi.data.social.identity.WorkId?,
    val topic: String,
)
interface SocialThreadCatalog {
    suspend fun discover(
        work: WorkIdentity,
        episodeKey: EpisodeKey,
        selfMxid: String,
    ): SocialResult<List<DiscoveredThread>>

    /** V2.1: list every joined room owned by [authorMxid], regardless of work. */
    suspend fun discoverRoomsFor(authorMxid: String): SocialResult<List<AuthorRoom>>}

/**
 * Production catalog backed by the home rooms. A friend thread for a work is found in their home
 * room (see [HomeThreads]); the room and thread bindings are made here so [ThreadRef] stays usable
 * by the existing [eu.kanade.tachiyomi.data.social.matrix.SocialThreadRepository].
 */
class HomeSocialThreadCatalog(
    private val homes: HomeRoomService,
    private val threads: HomeThreads,
    private val clientProvider: () -> Client?,
) : SocialThreadCatalog {

    override suspend fun discover(
        work: WorkIdentity,
        episodeKey: EpisodeKey,
        selfMxid: String,
    ): SocialResult<List<DiscoveredThread>> {
        val client = clientProvider() ?: return SocialResult.Failure(
            SocialError.Auth(AuthFailureReason.NOT_ALLOWED, "No Matrix session active"),
        )
        val discovered = mutableListOf<DiscoveredThread>()
        for (owner in homes.homes.value.keys) {
            val thread = try {
                threads.find(owner, work.id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (t: Throwable) {
                null
            } ?: continue
            threads.bind(thread)
            val room = runCatching { client.getRoom(thread.roomId) }.getOrNull()
            val displayName = runCatching { room?.memberDisplayName(owner) }.getOrNull()
                ?: owner.substringBefore(':').removePrefix("@")
            val avatarUrl = runCatching { room?.memberAvatarUrl(owner) }.getOrNull()
            discovered += DiscoveredThread(
                // One thread per work: the episode is a tag on the messages, not part of the thread.
                ref = ThreadRef(owner, work.id, EpisodeKey.MAIN),
                displayName = displayName,
                avatarUrl = avatarUrl,
                roomId = thread.roomId,
                threadRootEventId = thread.rootEventId,
                isOwn = owner == selfMxid,
            )
        }
        return SocialResult.Success(discovered)
    }

    override suspend fun discoverRoomsFor(authorMxid: String): SocialResult<List<AuthorRoom>> {
        if (clientProvider() == null) {
            return SocialResult.Failure(SocialError.Auth(AuthFailureReason.NOT_ALLOWED, "No Matrix session active"))
        }
        val out = threads.threadsOf(authorMxid).map { thread ->
            AuthorRoom(
                roomId = thread.roomId,
                roomName = thread.title ?: thread.workId.value,
                workId = thread.workId,
                topic = HomeTopics.home(authorMxid),
            )
        }
        return SocialResult.Success(out)
    }
}

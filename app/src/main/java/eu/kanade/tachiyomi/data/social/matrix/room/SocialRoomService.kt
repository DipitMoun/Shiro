package eu.kanade.tachiyomi.data.social.matrix.room

import eu.kanade.tachiyomi.data.social.audience.AudiencePlan
import eu.kanade.tachiyomi.data.social.audience.AudiencePolicy
import eu.kanade.tachiyomi.data.social.audience.SocialFriend
import eu.kanade.tachiyomi.data.social.home.HomeRoomService
import eu.kanade.tachiyomi.data.social.home.HomeThreads
import eu.kanade.tachiyomi.data.social.identity.WorkIdentity
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.SocialError
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialRoomKey
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState

/**
 * Where the conversation about a work happens. There is one home room per user, and one thread
 * per work in it: [ensureRoom] gives that home room, [ensureThreadRoot] the thread of a work in
 * the user's own room.
 */
interface SocialRoomService {

    /** The home room of [authorMxid]: the user's own (created if needed) or a friend's. */
    suspend fun ensureRoom(
        authorMxid: String,
        authorDisplayName: String?,
        selfMxid: String,
        work: WorkIdentity,
        friends: List<SocialFriend>,
    ): SocialResult<EnsuredRoom>

    /**
     * The root of the thread of a work. Only its owner creates it: asking for a friend's room is a
     * permission error. [episodeKey] is ignored (one thread per work), kept for callers.
     */
    suspend fun ensureThreadRoot(
        roomKey: SocialRoomKey,
        episodeKey: String,
        workTitle: String?,
        medium: String = "anime",
    ): SocialResult<String>

    /** Invites a newly added friend into the user's home and library rooms. */
    suspend fun inviteFriendToOwnRooms(
        friendMxid: String,
        selfMxid: String,
    ): SocialResult<Unit>
}

data class EnsuredRoom(
    val roomId: String,
    val plan: AudiencePlan,
    val created: Boolean,
)

class HomeBackedSocialRoomService(
    private val homes: HomeRoomService,
    private val threads: HomeThreads,
    private val bindings: RoomBindingStore,
    private val session: MatrixSessionManager,
) : SocialRoomService {

    override suspend fun ensureRoom(
        authorMxid: String,
        authorDisplayName: String?,
        selfMxid: String,
        work: WorkIdentity,
        friends: List<SocialFriend>,
    ): SocialResult<EnsuredRoom> {
        val roomId = if (authorMxid == selfMxid) {
            homes.ensureOwnHomeRoom()
        } else {
            homes.homeRoomOf(authorMxid)
        } ?: return SocialResult.Failure(
            SocialError.Unknown(
                if (authorMxid == selfMxid) "Ton salon n'est pas encore prêt, réessaie dans un instant" else "Pas encore de salon pour cet ami",
            ),
        )
        val bound = bindings.bindRoom(SocialRoomKey(authorMxid = authorMxid, workId = work.id), roomId)
        if (bound is SocialResult.Failure) return bound
        val plan = AudiencePolicy.plan(selfUserId = selfMxid, workId = work.id, friends = friends)
        return SocialResult.Success(EnsuredRoom(roomId = roomId, plan = plan, created = false))
    }

    override suspend fun ensureThreadRoot(
        roomKey: SocialRoomKey,
        episodeKey: String,
        workTitle: String?,
        medium: String,
    ): SocialResult<String> {
        val self = (session.state.value as? SocialSessionState.Authenticated)?.account?.userId
        if (self == null || roomKey.authorMxid != self) {
            return SocialResult.Failure(SocialError.Permission("Seul le propriétaire du salon ouvre un fil"))
        }
        return when (val thread = threads.ensureOwnThread(roomKey.workId, workTitle, medium)) {
            is SocialResult.Success -> SocialResult.Success(thread.value.rootEventId)
            is SocialResult.Failure -> thread
        }
    }

    override suspend fun inviteFriendToOwnRooms(
        friendMxid: String,
        selfMxid: String,
    ): SocialResult<Unit> {
        homes.inviteNow(friendMxid)
        return SocialResult.Success(Unit)
    }
}

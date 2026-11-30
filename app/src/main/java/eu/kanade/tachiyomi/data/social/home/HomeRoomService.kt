package eu.kanade.tachiyomi.data.social.home

import android.content.Context
import androidx.core.content.edit
import eu.kanade.tachiyomi.data.social.friends.SocialFriendStore
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.room.RoomBindingStore
import eu.kanade.tachiyomi.data.social.matrix.room.MatrixRoomTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.MembershipState
import tachiyomi.core.common.util.system.logcat

/**
 * The home room and the library room of the user, and the ones of their friends.
 *
 * Each user owns both. Friends are invited to both: the home room is where everyone talks (and
 * where the work threads live), the library room only the owner writes to. A friend's invitation
 * is joined by the invite accepter like every other room of a friend.
 */
class HomeRoomService(
    context: Context,
    private val session: MatrixSessionManager,
    private val transport: MatrixRoomTransport,
    private val friends: SocialFriendStore,
    private val bindings: RoomBindingStore,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("social_home", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _homes = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Home room of each person we share one with (owner mxid to room id), the user's own included. */
    val homes: StateFlow<Map<String, String>> = _homes.asStateFlow()

    private val _libraries = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Library room of each person (owner mxid to room id). */
    val libraries: StateFlow<Map<String, String>> = _libraries.asStateFlow()

    @Volatile private var startedFor: String? = null

    /** Idempotent per account. Creates the user's rooms, keeps every friend invited to them, leaves the old ones. */
    @Synchronized
    fun start() {
        val self = selfMxid() ?: return
        if (startedFor == self) return
        startedFor = self
        scope.launch {
            friends.friends
                .map { list -> list.map { it.mxid }.toSet() }
                .distinctUntilChanged()
                .collect { ids ->
                    runCatching { ensureOwnRooms(self, ids) }
                        .onFailure { logcat(LogPriority.WARN, it) { "home rooms sync failed" } }
                    refresh()
                    runCatching { leaveLegacyRooms(self) }
                runCatching { leaveLegacyLibraryRooms(self) }
                        .onFailure { logcat(LogPriority.WARN, it) { "legacy rooms leave failed" } }
                }
        }
        scope.launch { refresh() }
        // A room that could not be created (no network at launch) is tried again later.
        scope.launch {
            var attempts = 0
            while (attempts < MAX_RETRIES && (ownHomeRoomId() == null || ownLibraryRoomId() == null)) {
                delay(RETRY_MS)
                attempts++
                runCatching { ensureOwnRooms(self, friends.friends.value.mapTo(mutableSetOf()) { it.mxid }) }
                refresh()
                runCatching { leaveLegacyRooms(self) }
                    runCatching { leaveLegacyLibraryRooms(self) }
            }
        }
    }

    /** Reads the joined rooms again. */
    suspend fun refresh() {
        val client = session.clientOrNull() ?: return
        val self = selfMxid() ?: return
        val friendIds = friends.friends.value.mapTo(mutableSetOf()) { it.mxid } + self
        val homes = mutableMapOf<String, String>()
        val libraries = mutableMapOf<String, String>()
        for (room in client.rooms()) {
            if (runCatching { room.membership() }.getOrNull() != Membership.JOINED) {
                val pendingTopic = runCatching { room.topic() }.getOrNull()
                if (HomeTopics.libraryOwner(pendingTopic) != null || HomeTopics.homeOwner(pendingTopic) != null) {
                    logcat(LogPriority.INFO) { "library room: ${room.id()} topic=$pendingTopic membership=${runCatching { room.membership() }.getOrNull()} (not joined)" }
                }
                continue
            }
            val topic = runCatching { room.topic() }.getOrNull()
            HomeTopics.homeOwner(topic)?.takeIf { it in friendIds }?.let { homes[it] = room.id() }
            HomeTopics.libraryOwner(topic)?.takeIf { it in friendIds }?.let { libraries[it] = room.id() }
            HomeTopics.libraryOwner(topic)?.let { owner ->
                logcat(LogPriority.INFO) { "library room: seen room ${room.id()} of $owner, name=${runCatching { room.displayName() }.getOrNull()}, kept=${owner in friendIds}" }
            }
        }
        _homes.value = homes
        _libraries.value = libraries
    }

    fun homeRoomOf(owner: String): String? = _homes.value[owner]

    fun libraryRoomOf(owner: String): String? = _libraries.value[owner]

    fun ownHomeRoomId(): String? = selfMxid()?.let { _homes.value[it] ?: prefs.getString(KEY_HOME + it, null) }

    fun ownLibraryRoomId(): String? = selfMxid()?.let { _libraries.value[it] ?: prefs.getString(KEY_LIBRARY + it, null) }

    /** The user's home room, created now when it does not exist yet. Null when that is not possible. */
    suspend fun ensureOwnHomeRoom(): String? {
        val self = selfMxid() ?: return null
        ownHomeRoomId()?.let { return it }
        runCatching { ensureOwnRooms(self, friends.friends.value.mapTo(mutableSetOf()) { it.mxid }) }
        refresh()
        return ownHomeRoomId()
    }

    /** Invites one friend to both rooms at once (the friends list also does it, a little later). */
    suspend fun inviteNow(friendMxid: String) {
        listOfNotNull(ownHomeRoomId(), ownLibraryRoomId()).forEach { transport.invite(it, friendMxid) }
    }

    private suspend fun ensureOwnRooms(self: String, friendIds: Set<String>) = mutex.withLock {
        val client = session.clientOrNull() ?: return@withLock
        val name = runCatching { client.displayName() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: self.substringBefore(':').removePrefix("@")

        val homeId = ensureRoom(
            client = client,
            key = KEY_HOME + self,
            topic = HomeTopics.home(self),
            roomName = "Salon de $name",
            kind = "home",
            self = self,
            friendIds = friendIds,
            readOnlyForMembers = false,
        )
        val libraryId = ensureRoom(
            client = client,
            key = KEY_LIBRARY + self,
            topic = HomeTopics.library(self),
            roomName = "Bibliothèque de $name",
            kind = "library",
            self = self,
            friendIds = friendIds,
            readOnlyForMembers = true,
            encrypted = false,
        )
        _homes.value = _homes.value + listOfNotNull(homeId?.let { self to it })
        _libraries.value = _libraries.value + listOfNotNull(libraryId?.let { self to it })
    }

    private suspend fun ensureRoom(
        client: Client,
        key: String,
        topic: String,
        roomName: String,
        kind: String,
        self: String,
        friendIds: Set<String>,
        readOnlyForMembers: Boolean,
        encrypted: Boolean = true,
    ): String? {
        var roomId = prefs.getString(key, null)?.takeIf { isJoined(client, it) }
            ?: client.rooms().firstOrNull { room ->
                runCatching { room.topic() == topic && room.membership() == Membership.JOINED }.getOrDefault(false)
            }?.id()
        if (roomId == null) {
            val created = transport.createRoom(
                name = roomName,
                topic = topic,
                initialStateJson = """{"v":2,"kind":"$kind","owner":"$self"}""",
                invitees = friendIds.toList(),
                readOnlyForMembers = readOnlyForMembers,
                encrypted = encrypted,
            )
            roomId = (created as? SocialResult.Success)?.value ?: return null
            logcat(LogPriority.INFO) { "$kind room created" }
        }
        prefs.edit { putString(key, roomId) }

        val room = runCatching { client.getRoom(roomId) }.getOrNull() ?: return roomId
        for (friend in friendIds) {
            val membership = runCatching { room.member(friend).membership }.getOrNull()
            if (membership is MembershipState.Join || membership is MembershipState.Invite) continue
            transport.invite(roomId, friend)
        }
        return roomId
    }

    /**
     * The rooms of the first model (one per author and work) are left once, after the new home
     * room exists: the new model starts from zero, as decided.
     */
    private suspend fun leaveLegacyRooms(self: String) {
        if (ownHomeRoomId() == null) return
        val flag = KEY_LEGACY_LEFT + self
        if (prefs.getBoolean(flag, false)) return
        val client = session.clientOrNull() ?: return
        var left = 0
        for (room in client.rooms()) {
            if (!HomeTopics.isLegacyWorkRoom(runCatching { room.topic() }.getOrNull())) continue
            if (runCatching { room.membership() }.getOrNull() != Membership.JOINED) continue
            if (runCatching { room.leave() }.isSuccess) left++
        }
        runCatching { bindings.clear() }
        prefs.edit { putBoolean(flag, true) }
        logcat(LogPriority.INFO) { "legacy work rooms left: $left" }
    }

    /** The encrypted library rooms of the first version are left once: the new ones are not encrypted. */
    private suspend fun leaveLegacyLibraryRooms(self: String) {
        val flag = KEY_LEGACY_LIBRARY_LEFT + self
        if (prefs.getBoolean(flag, false)) return
        if (ownLibraryRoomId() == null) return
        val client = session.clientOrNull() ?: return
        var left = 0
        for (room in client.rooms()) {
            if (!HomeTopics.isLegacyLibrary(runCatching { room.topic() }.getOrNull())) continue
            if (runCatching { room.membership() }.getOrNull() != Membership.JOINED) continue
            if (runCatching { room.leave() }.isSuccess) left++
        }
        prefs.edit { putBoolean(flag, true) }
        logcat(LogPriority.INFO) { "legacy library rooms left: $left" }
    }

    private fun isJoined(client: Client, roomId: String): Boolean =
        runCatching { client.getRoom(roomId)?.membership() == Membership.JOINED }.getOrDefault(false)

    private fun selfMxid(): String? = (session.state.value as? SocialSessionState.Authenticated)?.account?.userId

    private companion object {
        const val KEY_HOME = "own_home_"
        const val KEY_LIBRARY = "own_library2_"
        const val KEY_LEGACY_LIBRARY_LEFT = "legacy_library_left_"
        const val KEY_LEGACY_LEFT = "legacy_left_"
        const val RETRY_MS = 30_000L
        const val MAX_RETRIES = 20
    }
}

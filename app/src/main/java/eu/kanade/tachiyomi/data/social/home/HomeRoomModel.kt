package eu.kanade.tachiyomi.data.social.home

import eu.kanade.tachiyomi.data.social.WorkSourceRef
import eu.kanade.tachiyomi.data.social.identity.WorkId
import eu.kanade.tachiyomi.data.social.matrix.MatrixIds
import eu.kanade.tachiyomi.data.social.matrix.SocialRoomKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The rooms of the second model (see docs/social/ROOMS-V2-DECISIONS.md): one *home* room per
 * user, with all their friends in it, and a *library* room next to it. The story and activity
 * rooms stay as they are.
 */
object HomeTopics {
    private const val HOME = "shiro:home:"
    private const val LIBRARY = "shiro:library2:"

    /** The first library rooms were encrypted, so a new device could not read them: they are left. */
    private const val LEGACY_LIBRARY = "shiro:library:"

    fun home(ownerMxid: String): String = HOME + ownerMxid

    fun library(ownerMxid: String): String = LIBRARY + ownerMxid

    fun homeOwner(topic: String?): String? = ownerAfter(topic, HOME)

    fun libraryOwner(topic: String?): String? = ownerAfter(topic, LIBRARY)

    fun isLegacyLibrary(topic: String?): Boolean = ownerAfter(topic, LEGACY_LIBRARY) != null

    private fun ownerAfter(topic: String?, prefix: String): String? =
        topic?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { MatrixIds.isValidUserId(it) }

    /** Rooms of the first model: one per (author, work). The app leaves them once, on the update. */
    fun isLegacyWorkRoom(topic: String?): Boolean = topic != null && SocialRoomKey.parseTopic(topic) != null
}

/**
 * The first message of a work's thread in its owner's home room. Only the owner posts it, and a
 * reader ignores one posted by anybody else, so a friend cannot open a thread in someone's room.
 * The thread has one root per work: the episode is a tag on each message, not a thread.
 */
object WorkThreadRoot {

    private const val LABEL = "Fil"
    private const val SEPARATOR = " · "

    /** Readable without Shiro, and it carries the work id so the thread can be found back. */
    fun body(title: String?, workId: WorkId): String {
        val label = title?.takeIf { it.isNotBlank() }?.replace(SEPARATOR, " - ") ?: workId.value
        return "$LABEL$SEPARATOR$label$SEPARATOR${workId.value}"
    }

    /** The work of a thread root, or null when [body] is not one. */
    fun workIdOf(body: String): WorkId? {
        val parts = body.split(SEPARATOR)
        if (parts.size < 3 || parts.first() != LABEL) return null
        return WorkId.parse(parts.last())
    }

    /** The title written in a thread root, without the work id. */
    fun titleOf(body: String): String? {
        val parts = body.split(SEPARATOR)
        if (parts.size < 3 || parts.first() != LABEL) return null
        return parts.subList(1, parts.size - 1).joinToString(SEPARATOR).takeIf { it.isNotBlank() }
    }

    /** Content to send as the root: the old `org.shiro.thread` marker is kept, with a work-wide key. */
    fun content(title: String?, workId: WorkId, medium: String): String = buildJsonObject {
        put("msgtype", "m.text")
        put("body", body(title, workId))
        put(
            "org.shiro.thread",
            buildJsonObject {
                put("v", 2)
                put("workId", workId.value)
                put("episodeKey", "MAIN")
                put("medium", medium)
            },
        )
    }.toString()
}

/** The episode or chapter a message of a thread is about. It is mandatory in a work thread. */
object EpisodeTag {
    const val FIELD = "org.shiro.ep"

    /** Extra content for a message about [number] (an episode number, or a chapter number). */
    fun extraJson(number: Double): String = """{"$FIELD":${formatNumber(number)}}"""

    /** Reads the tag back from the raw JSON of an event. Null when there is none. */
    fun parse(rawContentJson: String?): Double? {
        if (rawContentJson.isNullOrBlank()) return null
        val match = Regex("\"" + Regex.escape(FIELD) + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").find(rawContentJson)
        return match?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    fun label(number: Double, isManga: Boolean): String =
        (if (isManga) "Ch. " else "Ép. ") + formatNumber(number)

    private fun formatNumber(number: Double): String =
        if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()
}

/** A message about an episode you have not seen yet is hidden until you touch it. */
object SpoilerRules {

    /**
     * @param messageEpisode the episode the message is tagged with
     * @param seenUpTo the highest episode the reader has seen; null when none
     */
    fun isHidden(messageEpisode: Double?, seenUpTo: Double?): Boolean {
        if (messageEpisode == null) return false
        return seenUpTo == null || messageEpisode > seenUpTo
    }
}

/**
 * What the library room holds for one work: everything the app needs to find that exact work
 * again, whether it comes from one source or from several (multi-source).
 */
@Serializable
data class LibraryEntry(
    /** `anime` or `manga`. */
    @SerialName("k") val kind: String,
    /** Canonical work id (`anilist:123`, `local:…`). */
    @SerialName("id") val workId: String,
    @SerialName("ids") val ids: Map<String, String> = emptyMap(),
    @SerialName("t") val title: String,
    @SerialName("c") val coverUrl: String? = null,
    /** Extension, source and address of the work for the owner. */
    @SerialName("s") val source: WorkSourceRef? = null,
    /** For a multi-source work: its catalogue entry (`anilist:123`), which any friend can resolve. */
    @SerialName("cat") val catalogId: String? = null,
    @SerialName("at") val addedAt: Long = 0L,
) {
    val isManga: Boolean get() = kind == WorkSourceRef.MANGA
}

object LibraryEntryCodec {
    const val MSGTYPE = "org.shiro.library.work"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** Content of the message that holds [entry] in the library room. */
    fun content(entry: LibraryEntry): String = buildJsonObject {
        put("msgtype", MSGTYPE)
        put("body", json.encodeToString(LibraryEntry.serializer(), entry))
    }.toString()

    fun decode(msgtype: String, body: String): LibraryEntry? {
        if (msgtype != MSGTYPE) return null
        val entry = runCatching { json.decodeFromString(LibraryEntry.serializer(), body) }.getOrNull() ?: return null
        if (entry.title.isBlank() || WorkId.parse(entry.workId) == null) return null
        if (entry.kind != WorkSourceRef.ANIME && entry.kind != WorkSourceRef.MANGA) return null
        return entry.copy(coverUrl = entry.coverUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") })
    }
}

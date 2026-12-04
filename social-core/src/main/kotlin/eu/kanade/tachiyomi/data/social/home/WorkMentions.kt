package eu.kanade.tachiyomi.data.social.home

import eu.kanade.tachiyomi.data.social.WorkSourceRef
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A work named in a message with `#`. The message body keeps `#Title` as plain text, so an app
 * that does not know mentions still reads it. The list below travels beside it and says which work
 * each `#Title` is, and where to find it exactly.
 */
@Serializable
data class WorkMention(
    @SerialName("w") val workId: String,
    @SerialName("t") val title: String,
    @SerialName("k") val kind: String = WorkSourceRef.ANIME,
    @SerialName("c") val coverUrl: String? = null,
    @SerialName("s") val source: WorkSourceRef? = null,
    @SerialName("cat") val catalogId: String? = null,
) {
    val token: String get() = "#$title"
}

sealed interface MentionSegment {
    data class Text(val text: String) : MentionSegment
    data class Work(val mention: WorkMention) : MentionSegment
}

/** What the user is typing after a `#`: where it starts and what they have written of the title. */
data class MentionQuery(val start: Int, val text: String)

object WorkMentions {
    const val FIELD = "org.shiro.mentions"
    private const val MAX_QUERY = 40
    private const val MAX_PER_MESSAGE = 5

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun extraJson(mentions: List<WorkMention>): String? {
        val kept = mentions.distinctBy { it.workId }.take(MAX_PER_MESSAGE)
        if (kept.isEmpty()) return null
        return "{\"$FIELD\":" + json.encodeToString(kotlinx.serialization.builtins.ListSerializer(WorkMention.serializer()), kept) + "}"
    }

    /** Reads the mentions back from the raw JSON of an event. */
    fun parse(rawContentJson: String?): List<WorkMention> {
        if (rawContentJson.isNullOrBlank() || FIELD !in rawContentJson) return emptyList()
        val element = runCatching { Json.parseToJsonElement(rawContentJson) }.getOrNull() as? kotlinx.serialization.json.JsonObject
            ?: return emptyList()
        val list = element[FIELD] ?: return emptyList()
        return runCatching {
            json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(WorkMention.serializer()), list)
        }.getOrDefault(emptyList()).filter { it.title.isNotBlank() && it.workId.isNotBlank() }.take(MAX_PER_MESSAGE)
    }

    /**
     * Splits [body] into text and mentions. Each mention is found as `#Title` in the body, the
     * longest titles first so that "#One Piece" is not read as "#One".
     */
    fun segments(body: String, mentions: List<WorkMention>): List<MentionSegment> {
        if (mentions.isEmpty() || '#' !in body) return listOf(MentionSegment.Text(body))
        val ordered = mentions.sortedByDescending { it.title.length }
        val out = mutableListOf<MentionSegment>()
        var cursor = 0
        val text = StringBuilder()
        while (cursor < body.length) {
            val hit = if (body[cursor] == '#') ordered.firstOrNull { body.startsWith(it.token, cursor) } else null
            if (hit != null) {
                if (text.isNotEmpty()) {
                    out += MentionSegment.Text(text.toString())
                    text.clear()
                }
                out += MentionSegment.Work(hit)
                cursor += hit.token.length
            } else {
                text.append(body[cursor])
                cursor++
            }
        }
        if (text.isNotEmpty()) out += MentionSegment.Text(text.toString())
        return out
    }

    /** The `#…` the cursor is in, if any: from a `#` that starts a word, with no line break since. */
    fun activeQuery(text: String, cursor: Int): MentionQuery? {
        val end = cursor.coerceIn(0, text.length)
        val hash = text.lastIndexOf('#', end - 1)
        if (hash < 0) return null
        if (hash > 0 && !text[hash - 1].isWhitespace()) return null
        val typed = text.substring(hash + 1, end)
        if ('\n' in typed || typed.length > MAX_QUERY) return null
        return MentionQuery(start = hash, text = typed)
    }

    /** Puts the chosen work in place of the query. Returns the new text and where the cursor goes. */
    fun apply(text: String, cursor: Int, query: MentionQuery, mention: WorkMention): Pair<String, Int> {
        val end = cursor.coerceIn(query.start, text.length)
        val inserted = mention.token + " "
        val next = text.substring(0, query.start) + inserted + text.substring(end)
        return next to (query.start + inserted.length)
    }

    /** Only the mentions still written in [body] are sent. */
    fun stillPresent(body: String, mentions: List<WorkMention>): List<WorkMention> =
        mentions.filter { body.contains(it.token) }
}

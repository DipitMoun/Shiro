package eu.kanade.tachiyomi.data.social.home

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObject

/** Custom fields added to the content of a message (the episode tag, the mentions). */
object ExtraContent {

    private val json = Json { ignoreUnknownKeys = true }

    /** One JSON object with the fields of every non-null [parts], or null when there are none. */
    fun merge(vararg parts: String?): String? {
        val fields = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        for (part in parts) {
            val obj = part?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: continue
            fields.putAll(obj)
        }
        return if (fields.isEmpty()) null else JsonObject(fields).toString()
    }

    /** [contentJson] with the fields of [extraJson] added. [contentJson] itself when there are none. */
    fun addTo(contentJson: String, extraJson: String?): String {
        if (extraJson == null) return contentJson
        val base = runCatching { json.parseToJsonElement(contentJson) as? JsonObject }.getOrNull() ?: return contentJson
        val extra = runCatching { json.parseToJsonElement(extraJson) as? JsonObject }.getOrNull() ?: return contentJson
        return JsonObject(LinkedHashMap(base).apply { putAll(extra) }).toString()
    }
}

/**
 * The `m.thread` relation of a reply inside a work thread. Messages of a thread are sent as raw
 * events carrying it (the way every other custom message of the social layer is sent), so the thread
 * does not depend on the SDK opening a thread-focused timeline on a custom root.
 */
object ThreadRelation {

    /** [contentJson] made a reply in the thread of [rootEventId], optionally quoting [inReplyToEventId]. */
    fun attach(contentJson: String, rootEventId: String, inReplyToEventId: String? = null): String {
        val relation = kotlinx.serialization.json.buildJsonObject {
            put(
                "m.relates_to",
                kotlinx.serialization.json.buildJsonObject {
                    put("rel_type", "m.thread")
                    put("event_id", rootEventId)
                    put("is_falling_back", inReplyToEventId == null)
                    put(
                        "m.in_reply_to",
                        kotlinx.serialization.json.buildJsonObject { put("event_id", inReplyToEventId ?: rootEventId) },
                    )
                },
            )
        }.toString()
        return ExtraContent.addTo(contentJson, relation)
    }
}

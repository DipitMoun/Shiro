package eu.kanade.tachiyomi.data.social.story

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What a story shows. A photo or a video is a media message in the author's story room; a music
 * story is only a reference to an AnimeThemes theme (no file, no quota): the friend's app resolves
 * it when the story is played and streams it, and nothing of AnimeThemes is copied or re-hosted.
 */
sealed interface StoryContent {
    data class Media(
        val isVideo: Boolean,
        /** Opaque handle the media loader understands (a Matrix media source). */
        val source: Any,
        val mimeType: String?,
        val width: Int?,
        val height: Int?,
        val durationMs: Long?,
        val sizeBytes: Long?,
        /** A sound from AnimeThemes played over the photo or the video, when the author chose one. */
        val theme: ThemeRef? = null,
    ) : StoryContent

    data class Music(val theme: ThemeRef) : StoryContent
}

/** A theme of an anime, as AnimeThemes knows it, and where to start playing it. */
@Serializable
data class ThemeRef(
    /** AniList id of the anime: the identifier the app already holds for its library. */
    @SerialName("a") val anilistId: Long,
    /** AnimeThemes id of the theme (opening or ending). */
    @SerialName("th") val themeId: Long,
    /** Where the extract starts, in seconds. */
    @SerialName("s") val startSeconds: Int = 0,
    /** Label for the card, so something readable shows before (or without) the resolution. */
    @SerialName("t") val label: String? = null,
    /** "OP1", "ED2"…: lets a backup source find the title and artist when AnimeThemes is down. */
    @SerialName("sl") val slug: String? = null,
    /**
     * How long the extract plays, in seconds: absent is the 15 s of the first stories, 0 is up to
     * the end of the theme, anything else is a segment of that length.
     */
    @SerialName("d") val lengthSeconds: Int? = null,
) {
    fun encode(): String = JSON.encodeToString(serializer(), this)

    /** How long the story lasts, in ms, for a theme of [totalMs]: from the start to the end of the segment. */
    fun windowMs(totalMs: Int): Int {
        val left = (totalMs - startSeconds * 1000).coerceAtLeast(2_000)
        return when (val length = lengthSeconds) {
            null -> minOf(DEFAULT_SECONDS * 1000, left)
            0 -> left
            else -> minOf(length * 1000, left)
        }
    }

    companion object {
        /** Field of a photo or video message that carries its sound. */
        const val EXTRA_FIELD = "org.shiro.story.theme"

        /** Field of an extract story that carries its caption (the body holds the theme). */
        const val CAPTION_FIELD = "org.shiro.story.caption"

        const val DEFAULT_SECONDS = 15

        /** Custom message type of a music story. */
        const val MSGTYPE = "org.shiro.story.theme"

        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun decode(body: String): ThemeRef? =
            runCatching { JSON.decodeFromString(serializer(), body) }.getOrNull()
                ?.takeIf { it.anilistId > 0 && it.themeId > 0 && it.startSeconds >= 0 }
    }
}

data class StoryItem(
    val eventId: String,
    val authorMxid: String,
    val postedAtMillis: Long,
    val caption: String?,
    val content: StoryContent,
) {
    val expiresAtMillis: Long get() = StoryExpiry.expiresAt(postedAtMillis)
}

/** The stories of one person, oldest first, as Instagram shows them behind one avatar. */
data class StoryReel(
    val authorMxid: String,
    val items: List<StoryItem>,
    /** True when something in the reel is newer than what the user last watched. */
    val hasUnseen: Boolean,
)

object StoryReels {

    /**
     * Groups stories by author, keeps only the active ones, and puts the ones with something new
     * first (then the most recent). [seenUpTo] maps an author to the timestamp of the last story
     * of theirs the user watched.
     */
    fun build(
        items: List<StoryItem>,
        now: Long,
        seenUpTo: Map<String, Long>,
        selfMxid: String,
    ): List<StoryReel> =
        items
            .filter { StoryExpiry.isActive(it.postedAtMillis, now) }
            .groupBy { it.authorMxid }
            .map { (author, stories) ->
                val sorted = stories.sortedBy { it.postedAtMillis }
                StoryReel(
                    authorMxid = author,
                    items = sorted,
                    hasUnseen = author != selfMxid && sorted.any { it.postedAtMillis > (seenUpTo[author] ?: 0L) },
                )
            }
            .sortedWith(
                compareByDescending<StoryReel> { it.authorMxid == selfMxid }
                    .thenByDescending { it.hasUnseen }
                    .thenByDescending { it.items.last().postedAtMillis },
            )
}

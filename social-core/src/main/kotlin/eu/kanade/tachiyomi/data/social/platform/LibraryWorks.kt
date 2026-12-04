package eu.kanade.tachiyomi.data.social.platform

import eu.kanade.tachiyomi.data.social.WorkSourceRef
import kotlinx.coroutines.flow.Flow

/** The user's library, as the social features need it: one entry per anime or manga. */
interface LibraryWorks {
    fun anime(): Flow<List<LibraryWork>>
    fun manga(): Flow<List<LibraryWork>>
}

data class LibraryWork(
    /** [WorkSourceRef.ANIME] or [WorkSourceRef.MANGA]. */
    val kind: String,
    val id: Long,
    val sourceId: Long,
    val url: String,
    val title: String,
    val thumbnailUrl: String?,
    val dateAdded: Long,
    /** The catalogue entry of a multi-source work (`anilist:123`), null for a plain source entry. */
    val catalogId: String?,
    /** The extension that provides the work, when it is installed. */
    val sourceRef: WorkSourceRef?,
)

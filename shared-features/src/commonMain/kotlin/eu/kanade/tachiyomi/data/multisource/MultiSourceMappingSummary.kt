package eu.kanade.tachiyomi.data.multisource

/** What the work page shows of a multi-source mapping: progress, not the source list. */
data class MultiSourceMappingSummary(
    val loading: Boolean,
    val totalEpisodes: Int,
    val assignedEpisodes: Int,
    val complete: Boolean,
)

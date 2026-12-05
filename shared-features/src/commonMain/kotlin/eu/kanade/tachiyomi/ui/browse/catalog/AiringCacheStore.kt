package eu.kanade.tachiyomi.ui.browse.catalog

/** Persistent cache of airing schedules, kept between launches. */
internal expect object AiringCacheStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

package eu.kanade.tachiyomi.ui.browse.anime.source.browse

/** Whether browsing this source must leave no trace (incognito mode or incognito extension). */
fun interface AnimeSourceIncognito {
    fun isIncognito(sourceId: Long): Boolean
}

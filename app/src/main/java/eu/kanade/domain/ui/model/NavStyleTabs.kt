package eu.kanade.domain.ui.model

import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.history.HistoriesTab
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryTab
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryTab
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.social.home.SocialTab

// The tab objects live in the app, so the mapping stays here; NavStyle itself is shared.
val NavStyle.moreTab: Tab
    get() = when (this) {
        NavStyle.MOVE_MANGA_TO_MORE -> MangaLibraryTab
        NavStyle.MOVE_UPDATES_TO_MORE -> SocialTab
        NavStyle.MOVE_HISTORY_TO_MORE -> HistoriesTab
        NavStyle.MOVE_BROWSE_TO_MORE -> BrowseTab
    }

val NavStyle.tabs: List<Tab>
    get() = mutableListOf(
        AnimeLibraryTab,
        MangaLibraryTab,
        SocialTab,
        HistoriesTab,
        BrowseTab,
        MoreTab,
    ).apply { remove(moreTab) }

package eu.kanade.domain.ui.model

import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.history.HistoriesTab
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryTab
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab

val StartScreen.tab: Tab
    get() = when (this) {
        StartScreen.ANIME -> AnimeLibraryTab
        StartScreen.MANGA -> MangaLibraryTab
        StartScreen.UPDATES -> UpdatesTab
        StartScreen.HISTORY -> HistoriesTab
        StartScreen.BROWSE -> BrowseTab
    }

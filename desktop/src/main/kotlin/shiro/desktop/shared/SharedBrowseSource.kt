package shiro.desktop.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import eu.kanade.presentation.browse.anime.BrowseAnimeSourcePage
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.core.common.Constants
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreenModel

/**
 * The phone's source browsing on the PC. The site opens in the browser instead of a web view;
 * the source settings (Android preference screens) and migration are not on the PC.
 */
@Composable
fun SharedBrowseSource(
    screenModel: BrowseAnimeSourceScreenModel,
    onBack: () -> Unit,
    onOpenAnime: (Long) -> Unit,
    onEditCategories: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val site = (screenModel.source as? AnimeHttpSource)?.let { runCatching { it.getHomeUrl() }.getOrNull() }
    BrowseAnimeSourcePage(
        screenModel = screenModel,
        isLandscape = true,
        onBack = onBack,
        onWebViewClick = site?.let { url -> { uriHandler.openUri(url) } },
        onHelpClick = { uriHandler.openUri(Constants.URL_HELP) },
        onLocalSourceHelpClick = {},
        onSettingsClick = null,
        onOpenAnime = { onOpenAnime(it.id) },
        onOpenDuplicate = { onOpenAnime(it.id) },
        onEditCategories = onEditCategories,
    )
}

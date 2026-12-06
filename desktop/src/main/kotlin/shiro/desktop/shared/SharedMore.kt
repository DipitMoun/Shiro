package shiro.desktop.shared

import androidx.compose.runtime.Composable
import eu.kanade.domain.ui.model.NavStyle
import eu.kanade.presentation.more.MoreScreen
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.ui.more.DownloadQueueState

/**
 * The mobile More tab. The PC shows the entries it has (collections, settings, help) and leaves
 * out downloads, updates, stats, storage and player settings until they exist here.
 */
@Composable
fun SharedMore(onCategories: () -> Unit, onSettings: () -> Unit) {
    TachiyomiTheme {
        MoreScreen(
            downloadQueueStateProvider = { DownloadQueueState.Stopped },
            downloadedOnly = false,
            onDownloadedOnlyChange = null,
            incognitoMode = false,
            onIncognitoModeChange = null,
            navStyle = NavStyle.MOVE_HISTORY_TO_MORE,
            altTitle = "",
            onClickAlt = null,
            onClickDownloadQueue = null,
            onClickUpdates = null,
            onClickCategories = onCategories,
            onClickStats = null,
            onClickDataAndStorage = null,
            onClickPlayerSettings = null,
            onClickSettings = onSettings,
            onClickAbout = null,
        )
    }
}

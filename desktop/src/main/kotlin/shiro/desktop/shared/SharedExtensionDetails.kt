package shiro.desktop.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.kanade.presentation.browse.anime.AnimeExtensionDetailsScreen
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeExtensionDetailsEvent
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeExtensionDetailsScreenModel

/**
 * The phone's extension page on the PC. The source settings (Android preference screens) and
 * the system app page are not on the PC: their buttons are hidden.
 */
@Composable
fun SharedExtensionDetails(
    pkgName: String,
    icon: @Composable (AnimeExtension, Modifier) -> Unit,
    onBack: () -> Unit,
) {
    val screenModel = remember(pkgName) { AnimeExtensionDetailsScreenModel(pkgName = pkgName) }
    DisposableEffect(screenModel) { onDispose { screenModel.dispose() } }
    val state by screenModel.state.collectAsState()
    LaunchedEffect(screenModel) {
        screenModel.events.collect { if (it is AnimeExtensionDetailsEvent.Uninstalled) onBack() }
    }

    if (state.isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    AnimeExtensionDetailsScreen(
        navigateUp = onBack,
        state = state,
        onClickSourcePreferences = null,
        onClickEnableAll = { screenModel.toggleSources(true) },
        onClickDisableAll = { screenModel.toggleSources(false) },
        onClickClearCookies = screenModel::clearCookies,
        onClickUninstall = screenModel::uninstallExtension,
        onClickSource = screenModel::toggleSource,
        onClickIncognito = screenModel::toggleIncognito,
        icon = icon,
    )
}

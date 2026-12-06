package shiro.desktop.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.kanade.presentation.browse.anime.AnimeExtensionFilterScreen
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionFilterScreenModel
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionFilterState

/** The phone's extension language filter (and the +18 switch) on the PC. */
@Composable
fun SharedExtensionLanguages(onBack: () -> Unit) {
    val screenModel = remember { AnimeExtensionFilterScreenModel() }
    DisposableEffect(screenModel) { onDispose { screenModel.dispose() } }
    when (val state = screenModel.state.collectAsState().value) {
        AnimeExtensionFilterState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        is AnimeExtensionFilterState.Success -> AnimeExtensionFilterScreen(
            navigateUp = onBack,
            state = state,
            onClickToggle = screenModel::toggle,
            onToggleHideNsfw = screenModel::toggleHideNsfw,
        )
    }
}

package shiro.desktop.shared

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import eu.kanade.presentation.browse.anime.AnimeDiscoverScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.shared.model.dispose
import eu.kanade.tachiyomi.ui.browse.anime.source.discover.AnimeDiscoverScreenModel
import shiro.desktop.anime.Covers
import shiro.desktop.anime.Playback
import shiro.extensions.ExtensionHost
import shiro.library.AnimeLibrary
import tachiyomi.presentation.core.components.material.Scaffold

/**
 * Explorer, as on the phone: the mobile discovery page (catalogue carousel, recommendations).
 * A work opens as a multi-source anime on the PC work sheet. Telegram and local files are not on
 * the PC, so their cards are hidden. The sources and extensions stay on the PC screen behind
 * [onSources] until the mobile extensions section is shared.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedExplore(
    extensions: ExtensionHost,
    library: AnimeLibrary,
    covers: Covers,
    playback: Playback,
    onSources: () -> Unit,
) {
    val screenModel = remember { AnimeDiscoverScreenModel() }
    DisposableEffect(Unit) { onDispose { screenModel.dispose() } }
    LaunchedEffect(Unit) { screenModel.load() }
    val state by screenModel.state.collectAsState()
    var openAnimeId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(state.openAnimeId) {
        state.openAnimeId?.let {
            openAnimeId = it
            screenModel.consumeOpen()
        }
    }
    val listState = rememberLazyListState()

    val animeId = openAnimeId
    if (animeId != null) {
        AnimeWork(animeId, extensions, library, covers, playback, onBack = { openAnimeId = null }, onExplore = { openAnimeId = null })
        return
    }
    TachiyomiTheme {
        Scaffold(topBar = { AppBar(title = "Explorer", scrollBehavior = it) }) { contentPadding ->
            AnimeDiscoverScreen(
                state = state,
                contentPadding = contentPadding,
                listState = listState,
                onRetry = screenModel::retry,
                onOpenTelegramSource = null,
                onOpenLocalSource = null,
                onOpenWork = screenModel::open,
                extras = {
                    item(key = "pc-sources") {
                        TextPreferenceWidget(
                            title = "Sources et extensions",
                            subtitle = "Parcourir une source, installer une extension",
                            icon = Icons.Outlined.Extension,
                            onPreferenceClick = onSources,
                        )
                    }
                },
            )
        }
    }
}

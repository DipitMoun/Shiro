package shiro.desktop.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import eu.kanade.presentation.library.anime.AnimeLibraryNavigation
import eu.kanade.presentation.library.anime.AnimeLibraryScreen
import eu.kanade.presentation.library.manga.MangaLibraryNavigation
import eu.kanade.presentation.library.manga.MangaLibraryScreen
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.shared.model.dispose
import eu.kanade.domain.entries.anime.model.toSAnime
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibrarySettingsScreenModel
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryScreenModel
import eu.kanade.tachiyomi.ui.library.manga.MangaLibrarySettingsScreenModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import shiro.desktop.anime.AnimeSheet
import shiro.desktop.anime.Covers
import shiro.desktop.anime.Playback
import shiro.extensions.ExtensionHost
import shiro.library.AnimeLibrary
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiro.desktop.ui.ShiroPalette

/**
 * The mobile anime library screen, as is. The PC only says where its buttons lead: a work opens
 * the PC work sheet (until the work screen is shared too), search goes to Explorer.
 */
@Composable
fun SharedAnimeLibrary(
    extensions: ExtensionHost,
    library: AnimeLibrary,
    covers: Covers,
    playback: Playback,
    updater: AnimeLibraryUpdater,
    onExplore: () -> Unit,
    onEditCategories: () -> Unit,
) {
    val screenModel = remember { AnimeLibraryScreenModel() }
    val settingsScreenModel = remember { AnimeLibrarySettingsScreenModel() }
    DisposableEffect(Unit) {
        onDispose {
            screenModel.dispose()
            settingsScreenModel.dispose()
        }
    }
    var openAnimeId by remember { mutableStateOf<Long?>(null) }

    val animeId = openAnimeId
    if (animeId != null) {
        AnimeWork(animeId, library, playback, onBack = { openAnimeId = null })
        return
    }
    TachiyomiTheme {
        AnimeLibraryScreen(
            screenModel = screenModel,
            settingsScreenModel = settingsScreenModel,
            navigation = AnimeLibraryNavigation(
                openAnime = { openAnimeId = it },
                // The episode's video is resolved on the work sheet, which has the source at hand.
                playEpisode = { openAnimeId = it.animeId },
                globalSearch = { onExplore() },
                editCategories = onEditCategories,
                refresh = updater::start,
            ),
        )
    }
}

/** The mobile manga library screen. No manga sources run on the PC yet, so it lists what a backup brings. */
@Composable
fun SharedMangaLibrary(onExplore: () -> Unit, onEditCategories: () -> Unit) {
    val screenModel = remember { MangaLibraryScreenModel() }
    val settingsScreenModel = remember { MangaLibrarySettingsScreenModel() }
    DisposableEffect(Unit) {
        onDispose {
            screenModel.dispose()
            settingsScreenModel.dispose()
        }
    }
    TachiyomiTheme {
        MangaLibraryScreen(
            screenModel = screenModel,
            settingsScreenModel = settingsScreenModel,
            navigation = MangaLibraryNavigation(
                openManga = {},
                readChapter = {},
                globalSearch = { onExplore() },
                editCategories = onEditCategories,
                refresh = { false },
            ),
        )
    }
}

/** A work opened from a list: the shared work page, with its own back stack for related works. */
@Composable
internal fun AnimeWork(animeId: Long, library: AnimeLibrary, playback: Playback, onBack: () -> Unit) {
    var stack by remember(animeId) { mutableStateOf(listOf(animeId)) }
    SharedAnimeEntry(
        animeId = stack.last(),
        library = library,
        playback = playback,
        onBack = { if (stack.size > 1) stack = stack.dropLast(1) else onBack() },
        onOpenAnime = { stack = stack + it },
    )
}

/**
 * Library update on the PC: fetches each work's episode list from its source and stores it,
 * like the mobile update job without notifications or downloads.
 */
class AnimeLibraryUpdater(private val extensions: ExtensionHost, private val library: AnimeLibrary) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = Mutex()

    /** False when an update is already running, as the mobile screen expects. */
    fun start(category: Category?): Boolean {
        if (!running.tryLock()) return false
        scope.launch {
            try {
                Injekt.get<GetLibraryAnime>().await()
                    .filter { category == null || it.category == category.id }
                    .distinctBy { it.id }
                    .forEach { item ->
                        val source = extensions.source(item.anime.source) ?: return@forEach
                        runCatching { source.getEpisodeList(item.anime.toSAnime()) }
                            .onSuccess { library.syncEpisodes(item.id, it) }
                    }
            } finally {
                running.unlock()
            }
        }
        return true
    }
}

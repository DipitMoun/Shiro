package eu.kanade.tachiyomi.ui.browse

import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.anime.source.animeSourcesTab
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.manga.source.mangaSourcesTab
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

data object BrowseTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current is BrowseTab
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_browse_enter)
            return TabOptions(
                index = 3u,
                title = stringResource(MR.strings.browse),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    // Reselecting Explorer returns to the first tab (Anime Sources).
    override suspend fun onReselect(navigator: Navigator) {
        switchToTabNumberChannel.trySend(0)
    }

    private val switchToTabNumberChannel = Channel<Int>(1, BufferOverflow.DROP_OLDEST)

    /** Which page's extensions section a notification or a shortcut wants on screen. */
    enum class ExtensionScroll { ANIME, MANGA }

    private val _pendingExtensionScroll = MutableStateFlow<ExtensionScroll?>(null)
    val pendingExtensionScroll: StateFlow<ExtensionScroll?> = _pendingExtensionScroll.asStateFlow()

    fun clearPendingExtensionScroll() {
        _pendingExtensionScroll.value = null
    }

    // Extensions now live on the sources pages (0: anime, 1: manga), below the Telegram card.
    fun showExtension() {
        _pendingExtensionScroll.value = ExtensionScroll.MANGA
        switchToTabNumberChannel.trySend(TAB_MANGA)
    }

    fun showAnimeExtension() {
        _pendingExtensionScroll.value = ExtensionScroll.ANIME
        switchToTabNumberChannel.trySend(TAB_ANIME)
    }

    fun showTab(index: Int) {
        switchToTabNumberChannel.trySend(index.coerceIn(TAB_ANIME, TAB_MANGA))
    }

    private const val TAB_ANIME = 0
    private const val TAB_MANGA = 1

    @Composable
    override fun Content() {
        val context = LocalContext.current

        // Hoisted for extensions tab's search bar
        val mangaExtensionsScreenModel = rememberScreenModel { MangaExtensionsScreenModel() }
        val mangaExtensionsState by mangaExtensionsScreenModel.state.collectAsState()

        val animeExtensionsScreenModel = rememberScreenModel { AnimeExtensionsScreenModel() }
        val animeExtensionsState by animeExtensionsScreenModel.state.collectAsState()

        // The colour of the carousel poster on screen, one per page: it tints the top of the Explorer.
        var animeTint by remember { mutableStateOf<Color?>(null) }
        var mangaTint by remember { mutableStateOf<Color?>(null) }

        val tabs = persistentListOf(
            animeSourcesTab(animeExtensionsScreenModel) { animeTint = it },
            mangaSourcesTab(mangaExtensionsScreenModel) { mangaTint = it },
        )

        val state = rememberPagerState { tabs.size }

        TabbedScreen(
            titleRes = MR.strings.browse,
            tabs = tabs,
            state = state,
            mangaSearchQuery = mangaExtensionsState.searchQuery,
            onChangeMangaSearchQuery = mangaExtensionsScreenModel::search,
            animeSearchQuery = animeExtensionsState.searchQuery,
            onChangeAnimeSearchQuery = animeExtensionsScreenModel::search,
            scrollable = true,
            backdropTints = listOf(animeTint, mangaTint),
        )
        LaunchedEffect(Unit) {
            switchToTabNumberChannel.receiveAsFlow()
                .collectLatest { state.scrollToPage(it) }
        }

        LaunchedEffect(Unit) {
            (context as? MainActivity)?.ready = true
        }
    }
}

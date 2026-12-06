package eu.kanade.presentation.browse.anime

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import eu.kanade.presentation.browse.RemoveEntryDialog
import eu.kanade.presentation.browse.anime.components.BrowseAnimeSourceToolbar
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.entries.anime.DuplicateAnimeDialog
import eu.kanade.presentation.util.collectAsPagedItems
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreenModel
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreenModel.Dialog
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreenModel.Listing
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.SourceFilterAnimeDialog
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.source.anime.model.StubAnimeSource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Browsing one source: popular, latest, search and filters, long press to add to the library.
 * The platform hooks are null where the platform has nothing to open (no web view or source
 * settings on the PC, no migration there yet).
 */
@Composable
fun BrowseAnimeSourcePage(
    screenModel: BrowseAnimeSourceScreenModel,
    isLandscape: Boolean,
    onBack: () -> Unit,
    onWebViewClick: (() -> Unit)?,
    onHelpClick: () -> Unit,
    onLocalSourceHelpClick: () -> Unit,
    onSettingsClick: (() -> Unit)?,
    onOpenAnime: (Anime) -> Unit,
    onOpenDuplicate: (Anime) -> Unit,
    onEditCategories: (() -> Unit)?,
    migrateDialog: (@Composable (Dialog.Migrate, onDismissRequest: () -> Unit) -> Unit)? = null,
) {
    val state by screenModel.state.collectAsState()

    val navigateUp: () -> Unit = {
        if (!state.isUserQuery && state.toolbarQuery != null) screenModel.setToolbarQuery(null) else onBack()
    }

    val source = screenModel.source
    if (source is StubAnimeSource) {
        MissingSourceScreen(source = source, navigateUp = navigateUp)
        return
    }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    var topBarHeight by remember { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface)
                    .onSizeChanged { topBarHeight = it.height },
            ) {
                BrowseAnimeSourceToolbar(
                    searchQuery = state.toolbarQuery,
                    onSearchQueryChange = screenModel::setToolbarQuery,
                    source = source,
                    displayMode = screenModel.displayMode,
                    onDisplayModeChange = { screenModel.displayMode = it },
                    navigateUp = navigateUp,
                    onWebViewClick = onWebViewClick,
                    onHelpClick = onLocalSourceHelpClick,
                    onSettingsClick = onSettingsClick,
                    onSearch = screenModel::search,
                )

                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    FilterChip(
                        selected = state.listing == Listing.Popular,
                        onClick = {
                            screenModel.resetFilters()
                            screenModel.setListing(Listing.Popular)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                        label = { Text(text = stringResource(MR.strings.popular)) },
                    )
                    if (source.supportsLatest) {
                        FilterChip(
                            selected = state.listing == Listing.Latest,
                            onClick = {
                                screenModel.resetFilters()
                                screenModel.setListing(Listing.Latest)
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.NewReleases,
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                )
                            },
                            label = { Text(text = stringResource(MR.strings.latest)) },
                        )
                    }
                    if (state.filters.isNotEmpty()) {
                        FilterChip(
                            selected = state.listing is Listing.Search,
                            onClick = screenModel::openFilterSheet,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.FilterList,
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                )
                            },
                            label = { Text(text = stringResource(MR.strings.action_filter)) },
                        )
                    }
                }

                HorizontalDivider()
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { paddingValues ->
        BrowseAnimeSourceContent(
            source = source,
            animeList = screenModel.animePagerFlowFlow.collectAsPagedItems(),
            columns = screenModel.getColumnsPreference(isLandscape),
            entries = screenModel.getColumnsPreferenceForCurrentOrientation(isLandscape),
            topBarHeight = topBarHeight,
            displayMode = screenModel.displayMode,
            snackbarHostState = snackbarHostState,
            contentPadding = paddingValues,
            onWebViewClick = onWebViewClick,
            onHelpClick = onHelpClick,
            onLocalAnimeSourceHelpClick = onLocalSourceHelpClick,
            onAnimeClick = onOpenAnime,
            onAnimeLongClick = { anime ->
                scope.launchIO {
                    val duplicateAnime = screenModel.getDuplicateAnimelibAnime(anime)
                    when {
                        anime.favorite -> screenModel.setDialog(Dialog.RemoveAnime(anime))
                        duplicateAnime != null -> screenModel.setDialog(Dialog.AddDuplicateAnime(anime, duplicateAnime))
                        else -> screenModel.addFavorite(anime)
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
        )
    }

    val onDismissRequest = { screenModel.setDialog(null) }
    when (val dialog = state.dialog) {
        is Dialog.Filter -> {
            SourceFilterAnimeDialog(
                onDismissRequest = onDismissRequest,
                filters = state.filters,
                onReset = screenModel::resetFilters,
                onFilter = { screenModel.search(filters = state.filters) },
                onUpdate = screenModel::setFilters,
            )
        }
        is Dialog.AddDuplicateAnime -> {
            DuplicateAnimeDialog(
                onDismissRequest = onDismissRequest,
                onConfirm = { screenModel.addFavorite(dialog.anime) },
                onOpenAnime = { onOpenDuplicate(dialog.duplicate) },
                onMigrate = {
                    if (migrateDialog != null) {
                        screenModel.setDialog(Dialog.Migrate(dialog.anime, dialog.duplicate))
                    } else {
                        onOpenDuplicate(dialog.duplicate)
                    }
                },
            )
        }
        is Dialog.Migrate -> migrateDialog?.invoke(dialog, onDismissRequest)
        is Dialog.RemoveAnime -> {
            RemoveEntryDialog(
                onDismissRequest = onDismissRequest,
                onConfirm = { screenModel.changeAnimeFavorite(dialog.anime) },
                entryToRemove = dialog.anime.title,
            )
        }
        is Dialog.ChangeAnimeCategory -> {
            ChangeCategoryDialog(
                initialSelection = dialog.initialSelection,
                onDismissRequest = onDismissRequest,
                onEditCategories = onEditCategories,
                onConfirm = { include, _ ->
                    screenModel.changeAnimeFavorite(dialog.anime)
                    screenModel.moveAnimeToCategories(dialog.anime, include)
                },
            )
        }
        null -> {}
    }
}

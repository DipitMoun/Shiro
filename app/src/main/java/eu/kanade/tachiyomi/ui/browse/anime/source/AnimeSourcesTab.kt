package eu.kanade.tachiyomi.ui.browse.anime.source

import eu.kanade.tachiyomi.util.system.isPackageInstalled
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.ui.browse.anime.migration.sources.MigrateAnimeSourceScreenModel
import eu.kanade.tachiyomi.ui.browse.anime.migration.anime.MigrateAnimeScreen
import eu.kanade.tachiyomi.ui.browse.anime.extension.details.AnimeExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsScreenModel
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionFilterScreen
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoresScreen
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.presentation.browse.anime.animeMigrationSection
import eu.kanade.presentation.browse.anime.rememberAnimeExtensionsSection
import eu.kanade.presentation.browse.anime.AnimeExtensionsSectionDialogs
import eu.kanade.presentation.browse.anime.animeExtensionsSection
import eu.kanade.presentation.browse.anime.AnimeExtensionsActions
import eu.kanade.presentation.browse.anime.ANIME_EXTENSIONS_HEADER_INDEX
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.ReportPosterTint
import eu.kanade.presentation.browse.anime.AnimeDiscoverScreen
import eu.kanade.presentation.browse.anime.components.AnimeExtensionIcon
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.data.multisource.MultiSourceMappingStore
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.ui.browse.anime.search.UnifiedAnimeSearchScreen
import eu.kanade.tachiyomi.ui.browse.anime.source.browse.BrowseAnimeSourceScreen
import eu.kanade.tachiyomi.ui.browse.anime.source.discover.AnimeDiscoverScreenModel
import eu.kanade.tachiyomi.ui.browse.telegram.TelegramSourceScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.domain.source.anime.interactor.GetRemoteAnime
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Composable
fun Screen.animeSourcesTab(
    extensionsScreenModel: AnimeExtensionsScreenModel,
    onPosterTint: (androidx.compose.ui.graphics.Color?) -> Unit = {},
): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val screenModel = rememberScreenModel { AnimeDiscoverScreenModel() }
    val state by screenModel.state.collectAsState()
    val extensionsState by extensionsScreenModel.state.collectAsState()
    val migrationModel = rememberScreenModel { MigrateAnimeSourceScreenModel() }
    val migrationState by migrationModel.state.collectAsState()

    val listState = rememberLazyListState()
    var migrationOpen by rememberSaveable { mutableStateOf(false) }
    var privateExtensionToUninstall by remember { mutableStateOf<AnimeExtension?>(null) }
    var extensionForBrowse by remember { mutableStateOf<AnimeExtension.Installed?>(null) }

    val mappingStore: MultiSourceMappingStore = remember { Injekt.get() }
    val extensionManager: AnimeExtensionManager = remember { Injekt.get() }
    val installedExtensions by extensionManager.installedExtensionsFlow.collectAsState(initial = emptyList())

    val allSourceIds = remember(installedExtensions) {
        installedExtensions.flatMap { it.sources }.map { it.id }.toSet()
    }
    var selectedSourceIds by remember(installedExtensions) {
        mutableStateOf(mappingStore.getSelectedSourceIds() ?: allSourceIds)
    }
    var showMappingSources by remember { mutableStateOf(false) }

    val toggleExtension: (AnimeExtension.Installed) -> Unit = { extension ->
        val ids = extension.sources.map { it.id }.toSet()
        selectedSourceIds = if (selectedSourceIds.containsAll(ids)) {
            selectedSourceIds - ids
        } else {
            selectedSourceIds + ids
        }
        mappingStore.setSelectedSourceIds(selectedSourceIds)
    }

    val selectAllExtensions = {
        selectedSourceIds = allSourceIds
        mappingStore.setSelectedSourceIds(allSourceIds)
    }

    LaunchedEffect(Unit) {
        screenModel.load()
    }

    LaunchedEffect(state.openAnimeId) {
        val animeId = state.openAnimeId ?: return@LaunchedEffect
        screenModel.consumeOpen()
        navigator.push(AnimeScreen(animeId, fromSource = true))
    }

    // "Show the extensions" from a notification or a shortcut: scroll to their section.
    val pendingScroll by BrowseTab.pendingExtensionScroll.collectAsState()
    LaunchedEffect(pendingScroll) {
        if (pendingScroll == BrowseTab.ExtensionScroll.ANIME) {
            listState.animateScrollToItem(ANIME_EXTENSIONS_HEADER_INDEX)
            BrowseTab.clearPendingExtensionScroll()
        }
    }

    val extensionsSection = rememberAnimeExtensionsSection(
        state = extensionsState,
        actions = AnimeExtensionsActions(
            onSearch = extensionsScreenModel::search,
            onLongClickItem = { extension ->
                when (extension) {
                    is AnimeExtension.Available -> extensionsScreenModel.installExtension(extension)
                    else -> {
                        if (context.isPackageInstalled(extension.pkgName)) {
                            extensionsScreenModel.uninstallExtension(extension)
                        } else {
                            privateExtensionToUninstall = extension
                        }
                    }
                }
            },
            onClickItemCancel = extensionsScreenModel::cancelInstallUpdateExtension,
            onOpenWebView = { extension ->
                extension.sources.getOrNull(0)?.let {
                    navigator.push(WebViewScreen(url = it.baseUrl, initialTitle = it.name, sourceId = it.id))
                }
            },
            onInstallExtension = extensionsScreenModel::installExtension,
            onUninstallExtension = { extensionsScreenModel.uninstallExtension(it) },
            onUpdateExtension = extensionsScreenModel::updateExtension,
            onTrustExtension = { extensionsScreenModel.trustExtension(it) },
            onOpenExtension = { navigator.push(AnimeExtensionDetailsScreen(it.pkgName)) },
            onClickUpdateAll = extensionsScreenModel::updateAllExtensions,
            onBrowseExtension = { extension ->
                when (extension.sources.size) {
                    0 -> Unit
                    1 -> navigator.push(
                        BrowseAnimeSourceScreen(
                            sourceId = extension.sources.first().id,
                            listingQuery = GetRemoteAnime.QUERY_POPULAR,
                        ),
                    )
                    else -> extensionForBrowse = extension
                }
            },
            onOpenFilter = { navigator.push(AnimeExtensionFilterScreen()) },
            onOpenRepos = { navigator.push(AnimeExtensionStoresScreen()) },
            icon = { extension, modifier -> AnimeExtensionIcon(extension = extension, modifier = modifier) },
            onRequestInstallPermission = { context.launchRequestPackageInstallsPermission() },
        ),
        installGranted = eu.kanade.presentation.util.rememberRequestPackageInstallsPermissionState(initialValue = true),
    )

    return TabContent(
        titleRes = AYMR.strings.label_anime_sources,
        badgeNumber = extensionsState.updates.takeIf { it > 0 },
        actions = persistentListOf(
            AppBar.Action(
                title = stringResource(MR.strings.action_global_search),
                icon = Icons.Outlined.TravelExplore,
                onClick = { navigator.push(UnifiedAnimeSearchScreen()) },
            ),
            AppBar.Action(
                title = "Extensions participantes",
                icon = Icons.Outlined.FilterList,
                onClick = { showMappingSources = true },
            ),
        ),
        content = { contentPadding, _ ->
            AnimeDiscoverScreen(
                state = state,
                contentPadding = contentPadding,
                listState = listState,
                onRetry = screenModel::retry,
                onOpenTelegramSource = {
                    navigator.push(TelegramSourceScreen())
                },
                onOpenLocalSource = {
                    navigator.push(
                        BrowseAnimeSourceScreen(
                            sourceId = LocalAnimeSource.ID,
                            listingQuery = GetRemoteAnime.QUERY_POPULAR,
                        ),
                    )
                },
                onOpenWork = screenModel::open,
                reportPosterTint = { posters, pager -> ReportPosterTint(posters, pager, onPosterTint) },
                extras = {
                    animeExtensionsSection(extensionsSection)
                    animeMigrationSection(
                        state = migrationState,
                        expanded = migrationOpen,
                        onToggleExpanded = { migrationOpen = !migrationOpen },
                        onClickItem = { source -> navigator.push(MigrateAnimeScreen(source.id)) },
                        onLongClickItem = { source ->
                            val id = source.id.toString()
                            context.copyToClipboard(id, id)
                        },
                        onToggleSortingMode = migrationModel::toggleSortingMode,
                        onToggleSortingDirection = migrationModel::toggleSortingDirection,
                        onOpenHelp = { uriHandler.openUri("https://github.com/DipitMoun/Shiro/issues") },
                    )
                },
            )

            AnimeExtensionsSectionDialogs(extensionsSection)
            extensionForBrowse?.let { extension ->
                AlertDialog(
                    onDismissRequest = { extensionForBrowse = null },
                    title = { Text(text = stringResource(MR.strings.browse)) },
                    text = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            extension.sources.forEach { source ->
                                TextButton(
                                    onClick = {
                                        extensionForBrowse = null
                                        navigator.push(
                                            BrowseAnimeSourceScreen(
                                                sourceId = source.id,
                                                listingQuery = GetRemoteAnime.QUERY_POPULAR,
                                            ),
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(text = source.name, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { extensionForBrowse = null }) {
                            Text(text = stringResource(MR.strings.action_cancel))
                        }
                    },
                )
            }
            privateExtensionToUninstall?.let { extension ->
                AlertDialog(
                    title = { Text(text = stringResource(MR.strings.ext_confirm_remove)) },
                    text = { Text(text = stringResource(MR.strings.remove_private_extension_message, extension.name)) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                extensionsScreenModel.uninstallExtension(extension)
                                privateExtensionToUninstall = null
                            },
                        ) { Text(text = stringResource(MR.strings.ext_remove)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { privateExtensionToUninstall = null }) {
                            Text(text = stringResource(MR.strings.action_cancel))
                        }
                    },
                    onDismissRequest = { privateExtensionToUninstall = null },
                )
            }

            if (showMappingSources) {
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(
                    onDismissRequest = { showMappingSources = false },
                    sheetState = sheetState,
                ) {
                    MappingExtensionsSheetContent(
                        extensions = installedExtensions.filter { it.sources.isNotEmpty() },
                        selectedSourceIds = selectedSourceIds,
                        onToggle = toggleExtension,
                        onSelectAll = selectAllExtensions,
                    )
                }
            }
        },
    )
}

@Composable
private fun MappingExtensionsSheetContent(
    extensions: List<AnimeExtension.Installed>,
    selectedSourceIds: Set<Long>,
    onToggle: (AnimeExtension.Installed) -> Unit,
    onSelectAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Extensions participantes au mapping",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSelectAll) {
                Text("Tout activer")
            }
        }
        Text(
            text = "Seules les extensions activées seront interrogées pour attribuer les épisodes. " +
                "Les changements s'appliquent au prochain mapping ou via « Relancer ».",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
            items(extensions, key = { it.pkgName }) { extension ->
                val sourceIds = extension.sources.map { it.id }
                val checked = sourceIds.isNotEmpty() && selectedSourceIds.containsAll(sourceIds)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimeExtensionIcon(
                        extension = extension,
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = extension.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (checked) "Participante" else "Exclue",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = checked,
                        onCheckedChange = { onToggle(extension) },
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

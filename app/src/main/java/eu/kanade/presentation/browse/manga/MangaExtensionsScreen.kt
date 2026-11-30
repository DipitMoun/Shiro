package eu.kanade.presentation.browse.manga

import tachiyomi.i18n.aniyomi.AYMR
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.MutableState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.browse.BaseBrowseItem
import eu.kanade.presentation.browse.manga.components.MangaExtensionIcon
import eu.kanade.presentation.components.WarningBanner
import eu.kanade.presentation.entries.components.DotSeparatorNoSpaceText
import eu.kanade.presentation.more.settings.screen.browse.MangaExtensionReposScreen
import eu.kanade.presentation.util.animateItemFastScroll
import eu.kanade.presentation.util.rememberRequestPackageInstallsPermissionState
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionUiModel
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionsScreenModel
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.theme.header
import tachiyomi.presentation.core.util.plus
import tachiyomi.presentation.core.util.secondaryItemAlpha

@Composable
fun MangaExtensionScreen(
    state: MangaExtensionsScreenModel.State,
    contentPadding: PaddingValues,
    searchQuery: String?,
    onLongClickItem: (MangaExtension) -> Unit,
    onClickItemCancel: (MangaExtension) -> Unit,
    onOpenWebView: (MangaExtension.Available) -> Unit,
    onInstallExtension: (MangaExtension.Available) -> Unit,
    onUninstallExtension: (MangaExtension) -> Unit,
    onUpdateExtension: (MangaExtension.Installed) -> Unit,
    onTrustExtension: (MangaExtension.Untrusted) -> Unit,
    onOpenExtension: (MangaExtension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    onRefresh: () -> Unit,
    onBrowseExtension: (MangaExtension.Installed) -> Unit,
) {
    val navigator = LocalNavigator.currentOrThrow

    PullRefresh(
        refreshing = state.isRefreshing,
        onRefresh = onRefresh,
        enabled = !state.isLoading,
    ) {
        when {
            state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))
            state.isEmpty -> {
                val msg = if (!searchQuery.isNullOrEmpty()) {
                    MR.strings.no_results_found
                } else {
                    MR.strings.empty_screen
                }
                EmptyScreen(
                    stringRes = msg,
                    modifier = Modifier.padding(contentPadding),
                    actions = persistentListOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.label_extension_repos,
                            icon = Icons.Outlined.Settings,
                            onClick = { navigator.push(MangaExtensionReposScreen()) },
                        ),
                    ),
                )
            }
            else -> {
                ExtensionContent(
                    state = state,
                    contentPadding = contentPadding,
                    onLongClickItem = onLongClickItem,
                    onClickItemCancel = onClickItemCancel,
                    onOpenWebView = onOpenWebView,
                    onInstallExtension = onInstallExtension,
                    onUninstallExtension = onUninstallExtension,
                    onUpdateExtension = onUpdateExtension,
                    onTrustExtension = onTrustExtension,
                    onOpenExtension = onOpenExtension,
                    onClickUpdateAll = onClickUpdateAll,
                    onBrowseExtension = onBrowseExtension,
                )
            }
        }
    }
}

@Composable
private fun ExtensionContent(
    state: MangaExtensionsScreenModel.State,
    contentPadding: PaddingValues,
    onLongClickItem: (MangaExtension) -> Unit,
    onOpenWebView: (MangaExtension.Available) -> Unit,
    onClickItemCancel: (MangaExtension) -> Unit,
    onInstallExtension: (MangaExtension.Available) -> Unit,
    onUninstallExtension: (MangaExtension) -> Unit,
    onUpdateExtension: (MangaExtension.Installed) -> Unit,
    onTrustExtension: (MangaExtension.Untrusted) -> Unit,
    onOpenExtension: (MangaExtension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    onBrowseExtension: (MangaExtension.Installed) -> Unit,
) {
    val context = LocalContext.current
    var trustState by remember { mutableStateOf<MangaExtension.Untrusted?>(null) }
    val installGranted = rememberRequestPackageInstallsPermissionState(initialValue = true)

    FastScrollLazyColumn(
        contentPadding = contentPadding + topSmallPaddingValues,
    ) {
        if (!installGranted && state.installer?.requiresSystemPermission == true) {
            item(key = "extension-permissions-warning") {
                WarningBanner(
                    textRes = MR.strings.ext_permission_install_apps_warning,
                    modifier = Modifier.clickable {
                        context.launchRequestPackageInstallsPermission()
                    },
                )
            }
        }

        state.items.forEach { (header, items) ->
            item(
                contentType = "header",
                key = "extensionHeader-${header.hashCode()}",
            ) {
                when (header) {
                    is MangaExtensionUiModel.Header.Resource -> {
                        val action: @Composable RowScope.() -> Unit =
                            if (header.textRes == MR.strings.ext_updates_pending) {
                                {
                                    Button(onClick = { onClickUpdateAll() }) {
                                        Text(
                                            text = stringResource(MR.strings.ext_update_all),
                                            style = LocalTextStyle.current.copy(
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            ),
                                        )
                                    }
                                }
                            } else {
                                {}
                            }
                        ExtensionHeader(
                            textRes = header.textRes,
                            modifier = Modifier.animateItemFastScroll(),
                            action = action,
                        )
                    }
                    is MangaExtensionUiModel.Header.Text -> {
                        ExtensionHeader(
                            text = header.text,
                            modifier = Modifier.animateItemFastScroll(),
                        )
                    }
                }
            }

            items(
                items = items,
                contentType = { "item" },
                key = { item ->
                    when (item.extension) {
                        is MangaExtension.Untrusted -> "extension-untrusted-${item.hashCode()}"
                        is MangaExtension.Installed -> "extension-installed-${item.hashCode()}"
                        is MangaExtension.Available -> "extension-available-${item.hashCode()}"
                    }
                },
            ) { item ->
                ExtensionItem(
                    modifier = Modifier.animateItemFastScroll(),
                    item = item,
                    onClickItem = {
                        when (it) {
                            is MangaExtension.Available -> onInstallExtension(it)
                            is MangaExtension.Installed -> onOpenExtension(it)
                            is MangaExtension.Untrusted -> {
                                trustState = it
                            }
                        }
                    },
                    onLongClickItem = onLongClickItem,
                    onClickItemSecondaryAction = {
                        when (it) {
                            is MangaExtension.Available -> onOpenWebView(it)
                            is MangaExtension.Installed -> onOpenExtension(it)
                            else -> {}
                        }
                    },
                    onClickItemCancel = onClickItemCancel,
                    onClickItemAction = {
                        when (it) {
                            is MangaExtension.Available -> onInstallExtension(it)
                            is MangaExtension.Installed -> {
                                if (it.hasUpdate) {
                                    onUpdateExtension(it)
                                } else {
                                    onOpenExtension(it)
                                }
                            }

                            is MangaExtension.Untrusted -> {
                                trustState = it
                            }
                        }
                    },
                    onBrowseExtension = onBrowseExtension,
                )
            }
        }
    }
    if (trustState != null) {
        ExtensionTrustDialog(
            onClickConfirm = {
                onTrustExtension(trustState!!)
                trustState = null
            },
            onClickDismiss = {
                onUninstallExtension(trustState!!)
                trustState = null
            },
            onDismissRequest = {
                trustState = null
            },
        )
    }
}

@Composable
private fun ExtensionItem(
    item: MangaExtensionUiModel.Item,
    onClickItem: (MangaExtension) -> Unit,
    onLongClickItem: (MangaExtension) -> Unit,
    onClickItemCancel: (MangaExtension) -> Unit,
    onClickItemAction: (MangaExtension) -> Unit,
    onClickItemSecondaryAction: (MangaExtension) -> Unit,
    modifier: Modifier = Modifier,
    onBrowseExtension: (MangaExtension.Installed) -> Unit,
) {
    val (extension, installStep) = item
    BaseBrowseItem(
        modifier = modifier
            .combinedClickable(
                onClick = { onClickItem(extension) },
                onLongClick = { onLongClickItem(extension) },
            ),
        onClickItem = { onClickItem(extension) },
        onLongClickItem = { onLongClickItem(extension) },
        icon = {
            Box(
                modifier = Modifier
                    .size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                val idle = installStep.isCompleted()
                if (!idle) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(40.dp),
                        strokeWidth = 2.dp,
                    )
                }

                val padding by animateDpAsState(
                    targetValue = if (idle) 0.dp else 8.dp,
                    label = "iconPadding",
                )
                MangaExtensionIcon(
                    extension = extension,
                    modifier = Modifier
                        .matchParentSize()
                        .padding(padding),
                )
            }
        },
        action = {
            ExtensionItemActions(
                extension = extension,
                installStep = installStep,
                onClickItemCancel = onClickItemCancel,
                onClickItemAction = onClickItemAction,
                onClickItemSecondaryAction = onClickItemSecondaryAction,
                onBrowseExtension = onBrowseExtension,
            )
        },
    ) {
        ExtensionItemContent(
            extension = extension,
            installStep = installStep,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ExtensionItemContent(
    extension: MangaExtension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(start = MaterialTheme.padding.medium),
    ) {
        Text(
            text = extension.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
        // Won't look good but it's not like we can ellipsize overflowing content
        FlowRow(
            modifier = Modifier.secondaryItemAlpha(),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                if (extension is MangaExtension.Installed && extension.lang.isNotEmpty()) {
                    Text(
                        text = LocaleHelper.getSourceDisplayName(
                            extension.lang,
                            LocalContext.current,
                        ),
                    )
                }

                if (extension.versionName.isNotEmpty()) {
                    Text(
                        text = extension.versionName,
                    )
                }

                val warning = when {
                    extension is MangaExtension.Untrusted -> MR.strings.ext_untrusted
                    extension is MangaExtension.Installed && extension.isObsolete -> MR.strings.ext_obsolete
                    extension.isNsfw -> MR.strings.ext_nsfw_short
                    else -> null
                }
                if (warning != null) {
                    Text(
                        text = stringResource(warning).uppercase(),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!installStep.isCompleted()) {
                    DotSeparatorNoSpaceText()
                    Text(
                        text = when (installStep) {
                            InstallStep.Pending -> stringResource(MR.strings.ext_pending)
                            InstallStep.Downloading -> stringResource(MR.strings.ext_downloading)
                            InstallStep.Installing -> stringResource(MR.strings.ext_installing)
                            else -> error("Must not show non-install process text")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtensionItemActions(
    extension: MangaExtension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
    onClickItemCancel: (MangaExtension) -> Unit = {},
    onClickItemAction: (MangaExtension) -> Unit = {},
    onClickItemSecondaryAction: (MangaExtension) -> Unit = {},
    onBrowseExtension: (MangaExtension.Installed) -> Unit = {},
) {
    val isIdle = installStep.isCompleted()

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        when {
            !isIdle -> {
                IconButton(onClick = { onClickItemCancel(extension) }) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(MR.strings.action_cancel),
                    )
                }
            }
            installStep == InstallStep.Error -> {
                IconButton(onClick = { onClickItemAction(extension) }) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(MR.strings.action_retry),
                    )
                }
            }
            installStep == InstallStep.Idle -> {
                when (extension) {
                    is MangaExtension.Installed -> {
                        IconButton(onClick = { onClickItemSecondaryAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(MR.strings.action_settings),
                            )
                        }


                        if (extension.sources.isNotEmpty()) {
                            IconButton(onClick = { onBrowseExtension(extension) }) {
                                Icon(
                                    imageVector = Icons.Outlined.TravelExplore,
                                    contentDescription = stringResource(MR.strings.browse),
                                )
                            }
                        }
                        if (extension.hasUpdate) {
                            IconButton(onClick = { onClickItemAction(extension) }) {
                                Icon(
                                    imageVector = Icons.Outlined.GetApp,
                                    contentDescription = stringResource(MR.strings.ext_update),
                                )
                            }
                        }
                    }
                    is MangaExtension.Untrusted -> {
                        IconButton(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = stringResource(MR.strings.ext_trust),
                            )
                        }
                    }
                    is MangaExtension.Available -> {
                        if (extension.sources.isNotEmpty()) {
                            IconButton(
                                onClick = { onClickItemSecondaryAction(extension) },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Public,
                                    contentDescription = stringResource(MR.strings.action_open_in_web_view),
                                )
                            }
                        }

                        IconButton(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.GetApp,
                                contentDescription = stringResource(MR.strings.ext_install),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExtensionHeader(
    textRes: StringResource,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    ExtensionHeader(
        text = stringResource(textRes),
        modifier = modifier,
        action = action,
    )
}

@Composable
fun ExtensionHeader(
    text: String,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.padding(horizontal = MaterialTheme.padding.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .padding(vertical = 8.dp)
                .weight(1f),
            style = MaterialTheme.typography.header,
        )
        action()
    }
}

@Composable
fun ExtensionTrustDialog(
    onClickConfirm: () -> Unit,
    onClickDismiss: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        title = {
            Text(text = stringResource(MR.strings.untrusted_extension))
        },
        text = {
            Text(text = stringResource(MR.strings.untrusted_extension_message))
        },
        confirmButton = {
            TextButton(onClick = onClickConfirm) {
                Text(text = stringResource(MR.strings.ext_trust))
            }
        },
        dismissButton = {
            TextButton(onClick = onClickDismiss) {
                Text(text = stringResource(MR.strings.ext_uninstall))
            }
        },
        onDismissRequest = onDismissRequest,
    )
}

/** What the page that hosts the extensions section does with a tap. */
class MangaExtensionsActions(
    val onSearch: (String?) -> Unit,
    val onLongClickItem: (MangaExtension) -> Unit,
    val onClickItemCancel: (MangaExtension) -> Unit,
    val onOpenWebView: (MangaExtension.Available) -> Unit,
    val onInstallExtension: (MangaExtension.Available) -> Unit,
    val onUninstallExtension: (MangaExtension) -> Unit,
    val onUpdateExtension: (MangaExtension.Installed) -> Unit,
    val onTrustExtension: (MangaExtension.Untrusted) -> Unit,
    val onOpenExtension: (MangaExtension.Installed) -> Unit,
    val onClickUpdateAll: () -> Unit,
    val onBrowseExtension: (MangaExtension.Installed) -> Unit,
    val onOpenFilter: () -> Unit,
    val onOpenRepos: () -> Unit,
)

/**
 * The extensions list as a piece of another page: the state it needs (the trust dialog, whether
 * the list of available extensions is open) is kept here, and the rows are added to the host's
 * lazy list by [mangaExtensionsSection].
 */
@Stable
class MangaExtensionsSection internal constructor(
    val state: MangaExtensionsScreenModel.State,
    val actions: MangaExtensionsActions,
    internal val trust: MutableState<MangaExtension.Untrusted?>,
    internal val availableOpen: MutableState<Boolean>,
    internal val installedOpen: MutableState<Boolean>,
    internal val installGranted: Boolean,
)

@Composable
fun rememberMangaExtensionsSection(
    state: MangaExtensionsScreenModel.State,
    actions: MangaExtensionsActions,
): MangaExtensionsSection {
    val trust = remember { mutableStateOf<MangaExtension.Untrusted?>(null) }
    val availableOpen = rememberSaveable { mutableStateOf(false) }
    val installedOpen = rememberSaveable { mutableStateOf(false) }
    val installGranted = rememberRequestPackageInstallsPermissionState(initialValue = true)
    return MangaExtensionsSection(state, actions, trust, availableOpen, installedOpen, installGranted)
}

/** The trust dialog of the section, outside the list. */
@Composable
fun MangaExtensionsSectionDialogs(section: MangaExtensionsSection) {
    val untrusted = section.trust.value ?: return
    ExtensionTrustDialog(
        onClickConfirm = {
            section.actions.onTrustExtension(untrusted)
            section.trust.value = null
        },
        onClickDismiss = {
            section.actions.onUninstallExtension(untrusted)
            section.trust.value = null
        },
        onDismissRequest = { section.trust.value = null },
    )
}

/**
 * Extensions as rows of the host's list: updates and installed ones first (they come from the
 * phone, so they show without a network), then the available ones in a section that is closed
 * until asked for or until a search is typed.
 */
fun LazyListScope.mangaExtensionsSection(section: MangaExtensionsSection) {
    val state = section.state
    val actions = section.actions
    val searching = !state.searchQuery.isNullOrEmpty()

    item(key = "extensions-header", contentType = "header") {
        Row(
            modifier = Modifier.padding(start = MaterialTheme.padding.medium, end = 4.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(AYMR.strings.label_manga_extensions),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onClick = actions.onOpenFilter) {
                Icon(Icons.Outlined.FilterList, contentDescription = stringResource(MR.strings.action_filter))
            }
            IconButton(onClick = actions.onOpenRepos) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(MR.strings.label_extension_repos))
            }
        }
    }
    if (!section.installGranted && state.installer?.requiresSystemPermission == true) {
        item(key = "extension-permissions-warning") {
            val context = LocalContext.current
            WarningBanner(
                textRes = MR.strings.ext_permission_install_apps_warning,
                modifier = Modifier.clickable { context.launchRequestPackageInstallsPermission() },
            )
        }
    }

    when {
        state.isLoading -> item(key = "extensions-loading") {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        state.isEmpty -> item(key = "extensions-empty") {
            Text(
                text = stringResource(if (searching) MR.strings.no_results_found else MR.strings.empty_screen),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(MaterialTheme.padding.medium),
            )
        }
        else -> {
            val (available, local) = state.items.entries.partition { (_, items) ->
                items.firstOrNull()?.extension is MangaExtension.Available
            }
            local.forEach { (header, items) ->
                val installedGroup = header is MangaExtensionUiModel.Header.Resource && header.textRes == MR.strings.ext_installed
                if (installedGroup) {
                    // The installed ones fold away like the available ones: the updates stay in sight.
                    val open = section.installedOpen.value
                    item(key = "extensions-installed-toggle", contentType = "header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { section.installedOpen.value = !section.installedOpen.value }
                                .padding(horizontal = MaterialTheme.padding.medium, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Installées (${items.size})",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.header,
                            )
                            Icon(
                                imageVector = if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                            )
                        }
                    }
                    if (open) extensionGroup(section, header, items, showHeader = false)
                } else {
                    extensionGroup(section, header, items)
                }
            }
            if (available.isNotEmpty()) {
                val count = available.sumOf { it.value.size }
                val open = section.availableOpen.value || searching
                item(key = "extensions-available-toggle", contentType = "header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !searching) { section.availableOpen.value = !section.availableOpen.value }
                            .padding(horizontal = MaterialTheme.padding.medium, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Disponibles ($count)",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.header,
                        )
                        Icon(
                            imageVector = if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                        )
                    }
                }
                if (open) available.forEach { (header, items) -> extensionGroup(section, header, items) }
            }
        }
    }
}

private fun LazyListScope.extensionGroup(
    section: MangaExtensionsSection,
    header: MangaExtensionUiModel.Header,
    items: List<MangaExtensionUiModel.Item>,
    showHeader: Boolean = true,
) {
    val actions = section.actions
    if (showHeader) item(contentType = "header", key = "extensionHeader-${header.hashCode()}") {
        when (header) {
            is MangaExtensionUiModel.Header.Resource -> {
                val action: @Composable RowScope.() -> Unit =
                    if (header.textRes == MR.strings.ext_updates_pending) {
                        {
                            Button(onClick = { actions.onClickUpdateAll() }) {
                                Text(
                                    text = stringResource(MR.strings.ext_update_all),
                                    style = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onPrimary),
                                )
                            }
                        }
                    } else {
                        {}
                    }
                ExtensionHeader(textRes = header.textRes, action = action)
            }
            is MangaExtensionUiModel.Header.Text -> ExtensionHeader(text = header.text)
        }
    }
    items(
        items = items,
        contentType = { "item" },
        key = { item ->
            when (item.extension) {
                is MangaExtension.Untrusted -> "extension-untrusted-${item.hashCode()}"
                is MangaExtension.Installed -> "extension-installed-${item.hashCode()}"
                is MangaExtension.Available -> "extension-available-${item.hashCode()}"
            }
        },
    ) { item ->
        ExtensionItem(
            modifier = Modifier.animateItem(),
            item = item,
            onClickItem = {
                when (it) {
                    is MangaExtension.Available -> actions.onInstallExtension(it)
                    is MangaExtension.Installed -> actions.onOpenExtension(it)
                    is MangaExtension.Untrusted -> section.trust.value = it
                }
            },
            onLongClickItem = actions.onLongClickItem,
            onClickItemSecondaryAction = {
                when (it) {
                    is MangaExtension.Available -> actions.onOpenWebView(it)
                    is MangaExtension.Installed -> actions.onOpenExtension(it)
                    else -> {}
                }
            },
            onClickItemCancel = actions.onClickItemCancel,
            onClickItemAction = {
                when (it) {
                    is MangaExtension.Available -> actions.onInstallExtension(it)
                    is MangaExtension.Installed -> if (it.hasUpdate) actions.onUpdateExtension(it) else actions.onOpenExtension(it)
                    is MangaExtension.Untrusted -> section.trust.value = it
                }
            },
            onBrowseExtension = actions.onBrowseExtension,
        )
    }
}

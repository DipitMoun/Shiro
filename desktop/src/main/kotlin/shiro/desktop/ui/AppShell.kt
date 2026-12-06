package shiro.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.matrix.SocialAccount
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.presentation.theme.TachiyomiTheme
import tachiyomi.presentation.core.components.material.NavigationRail
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.text.style.TextOverflow
import shiro.desktop.shared.AnimeLibraryUpdater
import shiro.desktop.shared.SharedAnimeLibrary
import shiro.desktop.shared.SharedMangaLibrary
import shiro.desktop.shared.SharedExplore
import shiro.desktop.shared.SharedMore
import shiro.desktop.anime.AnimeScreen
import shiro.desktop.anime.CategoriesView
import shiro.desktop.anime.PlaybackNotice
import shiro.desktop.anime.PlayerView
import shiro.desktop.anime.rememberPlayback
import shiro.desktop.anime.Covers
import shiro.desktop.social.DesktopSocial
import shiro.extensions.ExtensionHost
import shiro.library.AnimeLibrary
import shiro.desktop.update.UpdateResult

/** The places of the mobile app, in its order. */
enum class Place(val label: String, val icon: ImageVector) {
    AnimeLibrary("Animé", NavIcons.AnimeLibrary),
    MangaLibrary("Manga", NavIcons.MangaLibrary),
    Social("Social", NavIcons.Social),
    Explore("Explorer", NavIcons.Explore),
    More("Plus", NavIcons.More),
}

/** Inside Social, until its screens follow the mobile home. */
enum class SocialSection(val label: String) { Messages("Messages"), Friends("Amis"), Activity("Activité") }

/** Everything the window shows: the rail and the open place. Social places ask for sign-in; anime does not. */
@Composable
fun ShiroApp(
    social: DesktopSocial,
    extensions: ExtensionHost,
    library: AnimeLibrary,
    covers: Covers,
    update: UpdateResult?,
    place: Place,
    onPlace: (Place) -> Unit,
    socialSection: SocialSection,
    onSocialSection: (SocialSection) -> Unit,
    openRoomId: String?,
    onOpenRoom: (String?) -> Unit,
    openBrowser: (String) -> Unit,
    fullscreen: Boolean = false,
    onFullscreen: (Boolean) -> Unit = {},
) {
    val playback = rememberPlayback(openBrowser)
    val updater = remember(library) { AnimeLibraryUpdater(extensions, library) }
    val state by social.session.state.collectAsState()
    val restoring by social.restoring.collectAsState()
    val invites by social.invites.invites.collectAsState()
    var moreEntry by remember { mutableStateOf<MoreEntry?>(null) }
    var exploreSources by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (update is UpdateResult.Available) UpdateBanner(update, openBrowser)
            Row(Modifier.fillMaxSize()) {
                val signedIn = state as? SocialSessionState.Authenticated
                Rail(place, { if (it == Place.More) moreEntry = null; if (it == Place.Explore) exploreSources = false; onPlace(it) }, friendBadge = if (signedIn != null) invites.size else 0)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (place) {
                        Place.AnimeLibrary -> SharedAnimeLibrary(
                            extensions, library, covers, playback, updater,
                            onExplore = { onPlace(Place.Explore) },
                            onEditCategories = { moreEntry = MoreEntry.Categories; onPlace(Place.More) },
                        )
                        Place.MangaLibrary -> SharedMangaLibrary(
                            onExplore = { onPlace(Place.Explore) },
                            onEditCategories = { moreEntry = MoreEntry.Categories; onPlace(Place.More) },
                        )
                        Place.Explore -> if (exploreSources) {
                            Column(Modifier.fillMaxSize()) {
                                BackRow { exploreSources = false }
                                Box(Modifier.weight(1f)) { AnimeScreen(extensions, library, covers, playback) }
                            }
                        } else {
                            SharedExplore(
                                extensions, library, covers, playback,
                                onSources = { exploreSources = true },
                                onEditCategories = { moreEntry = MoreEntry.Categories; onPlace(Place.More) },
                            )
                        }
                        Place.More -> when (moreEntry) {
                            null -> SharedMore(
                                onCategories = { moreEntry = MoreEntry.Categories },
                                onSettings = { moreEntry = MoreEntry.Settings },
                            )
                            MoreEntry.Categories -> CategoriesView(library, onBack = { moreEntry = null })
                            MoreEntry.Settings -> Column(Modifier.fillMaxSize()) {
                                BackRow { moreEntry = null }
                                Box(Modifier.weight(1f)) {
                                    SignedIn(social, signedIn, restoring, openBrowser) { account, names ->
                                        SettingsScreen(social, account, names, update, openBrowser)
                                    }
                                }
                            }
                        }
                        Place.Social -> SignedIn(social, signedIn, restoring, openBrowser) { account, names ->
                            Column(Modifier.fillMaxSize()) {
                                SectionTabs(socialSection, onSocialSection)
                                Box(Modifier.weight(1f)) {
                                    when (socialSection) {
                                        SocialSection.Messages -> MessagesScreen(social, account.userId, names, openRoomId, onOpenRoom)
                                        SocialSection.Friends -> FriendsScreen(social, account.userId, account.displayName, names)
                                        SocialSection.Activity -> ActivityScreen(social, names)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // The player covers the whole window, as the mobile player activity does.
        playback.nowPlaying?.let { now ->
            PlayerView(
                now = now,
                fullscreen = fullscreen,
                onFullscreen = onFullscreen,
                onClose = { playback.close(); onFullscreen(false) },
                onOpenExternally = playback.externalName?.let { { playback.openExternally(now.video, now.title); playback.close(); onFullscreen(false) } },
            )
        }
        PlaybackNotice(playback)
      }
    }
}

/** The mobile navigation rail (HomeScreen on tablets): same component, items and theme colors. */
@Composable
private fun Rail(place: Place, onPlace: (Place) -> Unit, friendBadge: Int) {
    TachiyomiTheme {
        NavigationRail {
            Place.entries.forEach { entry ->
                val selected = entry == place
                NavigationRailItem(
                    selected = selected,
                    onClick = { if (!selected) onPlace(entry) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (entry == Place.Social && friendBadge > 0) {
                                    Badge { Text(friendBadge.toString()) }
                                }
                            },
                        ) {
                            Icon(entry.icon, contentDescription = null)
                        }
                    },
                    label = {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    alwaysShowLabel = true,
                )
            }
        }
    }
}

@Composable
private fun SectionTabs(current: SocialSection, onSection: (SocialSection) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 28.dp, top = 16.dp, bottom = 4.dp)) {
        SocialSection.entries.forEach { section ->
            val selected = section == current
            Column(Modifier.clickable { onSection(section) }.padding(end = 22.dp, top = 4.dp, bottom = 4.dp)) {
                Text(
                    section.label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) ShiroPalette.Paper else ShiroPalette.Mist,
                )
                Spacer(Modifier.height(4.dp))
                Box(Modifier.width(18.dp).height(2.dp).background(if (selected) ShiroPalette.Seal else ShiroPalette.Ink))
            }
        }
    }
}

/** Social screens need the Matrix account: its screen once signed in, the sign-in otherwise. */
@Composable
private fun SignedIn(
    social: DesktopSocial,
    signedIn: SocialSessionState.Authenticated?,
    restoring: Boolean,
    openBrowser: (String) -> Unit,
    content: @Composable (SocialAccount, Names) -> Unit,
) {
    when {
        signedIn != null -> {
            val account = signedIn.account
            content(account, rememberNames(social, account.userId, account.displayName))
        }
        restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = ShiroPalette.Paper)
        }
        else -> SignInScreen(social, openBrowser)
    }
}

@Composable
private fun BackRow(onBack: () -> Unit) {
    Row(Modifier.padding(start = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = ShiroPalette.Paper)
        }
    }
}

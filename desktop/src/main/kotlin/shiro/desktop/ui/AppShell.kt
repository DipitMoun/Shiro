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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import shiro.desktop.anime.AnimeScreen
import shiro.desktop.anime.Covers
import shiro.desktop.social.DesktopSocial
import shiro.extensions.ExtensionHost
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
    covers: Covers,
    update: UpdateResult?,
    place: Place,
    onPlace: (Place) -> Unit,
    socialSection: SocialSection,
    onSocialSection: (SocialSection) -> Unit,
    openRoomId: String?,
    onOpenRoom: (String?) -> Unit,
    openBrowser: (String) -> Unit,
) {
    val state by social.session.state.collectAsState()
    val restoring by social.restoring.collectAsState()
    val invites by social.invites.invites.collectAsState()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            if (update is UpdateResult.Available) UpdateBanner(update, openBrowser)
            Row(Modifier.fillMaxSize()) {
                val signedIn = state as? SocialSessionState.Authenticated
                Rail(place, onPlace, friendBadge = if (signedIn != null) invites.size else 0)
                Box(Modifier.width(1.dp).fillMaxHeight().background(ShiroPalette.InkLine))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (place) {
                        Place.AnimeLibrary -> AnimeLibraryScreen(onExplore = { onPlace(Place.Explore) })
                        Place.MangaLibrary -> MangaLibraryScreen()
                        Place.Explore -> AnimeScreen(extensions, covers, openBrowser)
                        Place.Social, Place.More -> when {
                            signedIn != null -> {
                                val account = signedIn.account
                                val names = rememberNames(social, account.userId, account.displayName)
                                if (place == Place.More) {
                                    SettingsScreen(social, account, names, update, openBrowser)
                                } else {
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
                            restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = ShiroPalette.Paper)
                            }
                            else -> SignInScreen(social, openBrowser)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Rail(place: Place, onPlace: (Place) -> Unit, friendBadge: Int) {
    Column(
        Modifier.width(84.dp).fillMaxHeight().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(ShiroLogo, contentDescription = "Shiro", modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(24.dp))
        Place.entries.forEach { entry ->
            RailItem(entry, selected = entry == place, badge = if (entry == Place.Social) friendBadge else 0) { onPlace(entry) }
        }
    }
}

@Composable
private fun RailItem(place: Place, selected: Boolean, badge: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The active place is marked by a thin seal-red bar at the edge.
        Box(Modifier.width(3.dp).height(28.dp).background(if (selected) ShiroPalette.Seal else ShiroPalette.Ink))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Icon(
                    place.icon,
                    contentDescription = place.label,
                    tint = if (selected) ShiroPalette.Paper else ShiroPalette.Mist,
                    modifier = Modifier.size(22.dp),
                )
                if (badge > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(start = 14.dp).size(8.dp).clip(CircleShape)
                            .background(ShiroPalette.Seal),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                place.label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) ShiroPalette.Paper else ShiroPalette.Mist,
            )
        }
        Spacer(Modifier.width(3.dp))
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

/** Until the library exists: where anime will land, and how to get some. */
@Composable
private fun AnimeLibraryScreen(onExplore: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Ta bibliothèque anime est vide", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
        Spacer(Modifier.height(8.dp))
        Text("Trouve un anime dans Explorer et ajoute-le à ta bibliothèque.", fontSize = 14.sp, color = ShiroPalette.Mist)
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.TextButton(onClick = onExplore) { Text("Ouvrir Explorer", color = ShiroPalette.Paper, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun MangaLibraryScreen() {
    Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Les mangas arrivent sur PC après l'anime", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
        Spacer(Modifier.height(8.dp))
        Text("Lecteur et extensions manga sont la prochaine grande étape.", fontSize = 14.sp, color = ShiroPalette.Mist)
    }
}

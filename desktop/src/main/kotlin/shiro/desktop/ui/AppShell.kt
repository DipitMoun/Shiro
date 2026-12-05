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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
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

enum class Place(val label: String, val icon: ImageVector) {
    Anime("Anime", Icons.Filled.PlayArrow),
    Messages("Messages", Icons.Filled.Email),
    Friends("Amis", Icons.Filled.Person),
    Activity("Activité", Icons.Filled.Notifications),
    Settings("Réglages", Icons.Filled.Settings),
}

/** Everything the window shows: the rail and the open place. Social places ask for sign-in; anime does not. */
@Composable
fun ShiroApp(
    social: DesktopSocial,
    extensions: ExtensionHost,
    covers: Covers,
    update: UpdateResult?,
    place: Place,
    onPlace: (Place) -> Unit,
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
                    when {
                        place == Place.Anime -> AnimeScreen(extensions, covers, openBrowser)
                        signedIn != null -> {
                            val account = signedIn.account
                            val names = rememberNames(social, account.userId, account.displayName)
                            when (place) {
                                Place.Messages -> MessagesScreen(social, account.userId, names, openRoomId, onOpenRoom)
                                Place.Friends -> FriendsScreen(social, account.userId, account.displayName, names)
                                Place.Activity -> ActivityScreen(social, names)
                                Place.Settings -> SettingsScreen(social, account, names, update, openBrowser)
                                Place.Anime -> Unit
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

@Composable
private fun Rail(place: Place, onPlace: (Place) -> Unit, friendBadge: Int) {
    Column(
        Modifier.width(84.dp).fillMaxHeight().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(ShiroLogo, contentDescription = "Shiro", modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(24.dp))
        Place.entries.forEach { entry ->
            RailItem(entry, selected = entry == place, badge = if (entry == Place.Friends) friendBadge else 0) { onPlace(entry) }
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

package shiro.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Entries of the mobile More screen that exist on PC so far, in the mobile order. */
enum class MoreEntry(val label: String, val icon: ImageVector) {
    Categories("Catégories", Icons.AutoMirrored.Outlined.List),
    Settings("Paramètres", Icons.Outlined.Settings),
}

@Composable
fun MoreView(onEntry: (MoreEntry) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        // The mobile More screen opens on the logo.
        Box(Modifier.padding(top = 36.dp, bottom = 24.dp).width(640.dp), contentAlignment = Alignment.Center) {
            Image(ShiroLogo, contentDescription = "Shiro", modifier = Modifier.size(64.dp))
        }
        Box(Modifier.width(640.dp).height(1.dp).background(ShiroPalette.InkLine))
        MoreEntry.entries.forEach { entry ->
            Row(
                Modifier.width(640.dp).clickable { onEntry(entry) }.padding(horizontal = 28.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(entry.icon, contentDescription = null, tint = ShiroPalette.Paper, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(20.dp))
                Text(entry.label, fontSize = 15.sp, color = ShiroPalette.Paper)
            }
        }
    }
}

package shiro.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.social.friends.SocialProfileLink
import eu.kanade.tachiyomi.data.social.matrix.SocialAccount
import kotlinx.coroutines.launch
import shiro.desktop.BuildInfo
import shiro.desktop.social.DesktopSocial
import shiro.desktop.update.UpdateResult
import java.awt.Desktop

@Composable
fun SettingsScreen(
    social: DesktopSocial,
    account: SocialAccount,
    names: Names,
    update: UpdateResult?,
    openBrowser: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var confirmLogout by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        PaneTitle("Réglages")

        Section("Compte")
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(account.userId, names.of(account.userId), 56.dp) { social.avatars.loadOwnAvatar() }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(names.of(account.userId), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(account.userId, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(account.homeserverUrl, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(SocialProfileLink.encode(account.userId, account.displayName)))
                copied = true
            }) { Text(if (copied) "Lien d'ami copié" else "Copier mon lien d'ami") }
            TextButton(onClick = { confirmLogout = true }) { Text("Se déconnecter", color = ShiroPalette.Seal) }
        }

        RecoverySection(social)

        Section("Application")
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).widthIn(max = 560.dp)) {
            Text("Shiro ${BuildInfo.VERSION_NAME} pour ordinateur", fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            when (update) {
                is UpdateResult.Available -> {
                    Text("La version ${update.versionName} est disponible.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { openBrowser(update.downloadUrl) }) { Text("Télécharger") }
                }
                null -> Text("Recherche de mise à jour", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Text("À jour.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "La bibliothèque, la lecture et Telegram arrivent dans les prochaines versions. " +
                    "Pour l'instant, l'ordinateur sert aux amis et aux messages.",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = { runCatching { Desktop.getDesktop().open(social.dirs.cacheDir.resolve("logs").apply { mkdirs() }) } },
                colors = ButtonDefaults.outlinedButtonColors(),
            ) { Text("Ouvrir le dossier des journaux") }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Se déconnecter de cet ordinateur ?") },
            text = { Text("Tes amis et tes messages restent sur ton compte. Tu pourras te reconnecter quand tu veux.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    scope.launch { social.signOut() }
                }) { Text("Se déconnecter", color = ShiroPalette.Seal) }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Annuler") } },
        )
    }
}

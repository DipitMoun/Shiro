package eu.kanade.tachiyomi.ui.social.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.social.matrix.session.SessionHealth

/** What the user reads when the Matrix session is not working, and what they can do about it. */
internal data class ConnectionNotice(
    val title: String,
    val text: String,
    val canRetry: Boolean,
    val canReconnect: Boolean,
)

internal fun connectionNotice(health: SessionHealth): ConnectionNotice? = when (health) {
    SessionHealth.Healthy -> null
    SessionHealth.Rejected -> ConnectionNotice(
        title = "Ta session Matrix n'est plus valide",
        text = "Le serveur l'a fermée. Sans elle, les photos, les messages et les stories ne fonctionnent pas. Reconnecte-toi.",
        canRetry = false,
        canReconnect = true,
    )
    SessionHealth.NoClient -> ConnectionNotice(
        title = "La connexion Matrix n'a pas démarré",
        text = "Réessaie. Si ça ne change rien, reconnecte-toi.",
        canRetry = true,
        canReconnect = true,
    )
    is SessionHealth.Unreachable -> ConnectionNotice(
        title = "Pas de connexion au serveur",
        text = "Vérifie ton réseau. Shiro réessaie tout seul, ta session reste ouverte.",
        canRetry = true,
        canReconnect = false,
    )
    is SessionHealth.Unknown -> ConnectionNotice(
        title = "La connexion Matrix échoue",
        text = health.detail.ifBlank { "Erreur inconnue." }.take(140),
        canRetry = true,
        canReconnect = true,
    )
}

/**
 * A thin strip pinned under the tabs: what is wrong in one line, what to do as a text button.
 * Only a refused session is shown in the error colour; a network problem fixes itself.
 */
@Composable
internal fun SocialConnectionBanner(
    notice: ConnectionNotice,
    onRetry: () -> Unit,
    onReconnect: () -> Unit,
) {
    val serious = notice.canReconnect && !notice.canRetry
    val iconTint = if (serious) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = if (notice.canReconnect) Icons.Outlined.LinkOff else Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.padding(top = 2.dp).size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(text = notice.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = notice.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (notice.canRetry) {
                    TextButton(onClick = onRetry) { Text("Réessayer") }
                }
                if (notice.canReconnect) {
                    TextButton(onClick = onReconnect) { Text("Se reconnecter") }
                }
            }
        }
    }
}

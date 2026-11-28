package eu.kanade.tachiyomi.ui.social.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
        title = "Serveur injoignable",
        text = "Vérifie ta connexion internet, puis réessaie. Ton compte n'a rien.",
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

@Composable
internal fun SocialConnectionBanner(
    notice: ConnectionNotice,
    onRetry: () -> Unit,
    onReconnect: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = notice.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = notice.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                if (notice.canReconnect) {
                    Button(onClick = onReconnect) { Text("Se reconnecter") }
                }
                if (notice.canRetry) {
                    OutlinedButton(onClick = onRetry) { Text("Réessayer") }
                }
            }
        }
    }
}

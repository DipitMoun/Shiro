package eu.kanade.tachiyomi.ui.social.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.social.home.LibraryRoomService
import eu.kanade.tachiyomi.ui.social.MiniCover
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * What the user shares of their library. Everything is shared by default; a work switched off is
 * removed from the library room, so nobody sees it, and it comes back when switched on again.
 */
class SharedLibraryScreen : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val service = remember { Injekt.get<LibraryRoomService>() }
        val entries by service.own.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        // Opening the screen makes sure the library is being read, whatever the listener did.
        LaunchedEffect(Unit) { service.start() }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Ma bibliothèque partagée") },
                    navigationIcon = {
                        IconButton(onClick = navigator::pop) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                        }
                    },
                )
            },
        ) { padding ->
            LazyColumn(contentPadding = padding) {
                item {
                    Text(
                        text = "Tes amis voient ces œuvres : ils peuvent les mentionner et ouvrir exactement la même version. Désactive celles que tu veux garder pour toi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                if (entries.isEmpty()) {
                    item {
                        Text(
                            text = "Ta bibliothèque est vide.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                items(entries, key = { it.entry.workId }) { own ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MiniCover(own.entry.coverUrl, width = 40)
                        Text(
                            text = own.entry.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = !own.hidden,
                            onCheckedChange = { shown -> scope.launch { service.setHidden(own.entry.workId, hidden = !shown) } },
                        )
                    }
                }
            }
        }
    }
}

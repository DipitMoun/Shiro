package shiro.desktop.anime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import shiro.desktop.ui.ShiroPalette
import shiro.library.AnimeLibrary
import shiro.library.LibraryCategory

private sealed interface CategoryDialog {
    data object Add : CategoryDialog
    data class Rename(val category: LibraryCategory) : CategoryDialog
    data class Delete(val category: LibraryCategory) : CategoryDialog
}

/** "Catégories" from the More screen: add, rename, delete. */
@Composable
fun CategoriesView(library: AnimeLibrary, onBack: () -> Unit) {
    val categories by remember { library.observeCategories() }.collectAsState(emptyList())
    var dialog by remember { mutableStateOf<CategoryDialog?>(null) }
    val scope = rememberCoroutineScope()
    fun run(block: () -> Unit) {
        scope.launch(Dispatchers.IO) { block() }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = ShiroPalette.Paper)
                }
                Spacer(Modifier.width(4.dp))
                Text("Catégories", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
            }
            if (categories.isEmpty()) {
                Text(
                    "Vous n'avez aucune catégorie. Appuyez sur « Ajouter » pour en créer une afin d'organiser votre bibliothèque.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = ShiroPalette.Mist,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp).width(560.dp),
                )
            }
            LazyColumn(contentPadding = PaddingValues(start = 28.dp, end = 28.dp, bottom = 96.dp)) {
                items(categories, key = { it.id }) { category ->
                    Row(Modifier.width(640.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            category.name,
                            fontSize = 15.sp,
                            color = ShiroPalette.Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { dialog = CategoryDialog.Rename(category) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Renommer la catégorie", tint = ShiroPalette.Mist, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { dialog = CategoryDialog.Delete(category) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Supprimer la catégorie", tint = ShiroPalette.Mist, modifier = Modifier.size(20.dp))
                        }
                    }
                    Box(Modifier.width(640.dp).height(1.dp).background(ShiroPalette.InkLine))
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { dialog = CategoryDialog.Add },
            containerColor = ShiroPalette.Paper,
            contentColor = ShiroPalette.Ink,
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Ajouter") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(28.dp),
        )
    }

    when (val d = dialog) {
        null -> Unit
        CategoryDialog.Add -> NameDialog(
            title = "Ajouter une catégorie",
            initial = "",
            taken = categories.map { it.name },
            onDismiss = { dialog = null },
            onConfirm = { name -> dialog = null; run { library.createCategory(name) } },
        )
        is CategoryDialog.Rename -> NameDialog(
            title = "Renommer la catégorie",
            initial = d.category.name,
            taken = categories.filter { it.id != d.category.id }.map { it.name },
            onDismiss = { dialog = null },
            onConfirm = { name -> dialog = null; run { library.renameCategory(d.category.id, name) } },
        )
        is CategoryDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            containerColor = ShiroPalette.InkRaised,
            title = { Text("Supprimer la catégorie", color = ShiroPalette.Paper) },
            text = {
                Text(
                    "Souhaitez-vous supprimer la catégorie « ${d.category.name} » ? Les animes qu'elle contient restent dans la bibliothèque.",
                    color = ShiroPalette.Mist,
                )
            },
            confirmButton = {
                TextButton(onClick = { dialog = null; run { library.deleteCategory(d.category.id) } }) {
                    Text("Supprimer", color = ShiroPalette.Seal)
                }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Annuler", color = ShiroPalette.Mist) } },
        )
    }
}

@Composable
private fun NameDialog(title: String, initial: String, taken: List<String>, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val trimmed = name.trim()
    val duplicate = taken.any { it.equals(trimmed, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShiroPalette.InkRaised,
        title = { Text(title, color = ShiroPalette.Paper) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Nom") },
                isError = duplicate,
                supportingText = if (duplicate) ({ Text("Une catégorie porte déjà ce nom.") }) else null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = ShiroPalette.Paper,
                    unfocusedTextColor = ShiroPalette.Paper,
                    focusedBorderColor = ShiroPalette.Paper,
                    focusedLabelColor = ShiroPalette.Paper,
                    cursorColor = ShiroPalette.Paper,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(trimmed) }, enabled = trimmed.isNotEmpty() && !duplicate) {
                Text("OK", color = if (trimmed.isNotEmpty() && !duplicate) ShiroPalette.Paper else ShiroPalette.Mist)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = ShiroPalette.Mist) } },
    )
}

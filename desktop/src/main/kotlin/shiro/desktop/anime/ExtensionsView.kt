package shiro.desktop.anime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import kotlinx.coroutines.launch
import shiro.desktop.ui.ShiroPalette
import shiro.extensions.AvailableExtension
import shiro.extensions.ExtensionHost
import shiro.extensions.LoadResult
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/** Repos, installed extensions and what the repos offer. */
@Composable
fun ExtensionsView(host: ExtensionHost) {
    val scope = rememberCoroutineScope()
    val repos by host.repos.collectAsState()
    val installed by host.installed.collectAsState()
    val failed by host.failed.collectAsState()
    var repoInput by remember { mutableStateOf("") }
    var repoError by remember { mutableStateOf<String?>(null) }
    var available by remember { mutableStateOf<List<AvailableExtension>?>(null) }
    var availableError by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val busy = remember { mutableStateMapOf<String, Boolean>() }
    val installErrors = remember { mutableStateMapOf<String, String>() }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        availableError = null
        scope.launch {
            try {
                val (list, failures) = host.available()
                available = list
                availableError = failures.entries.firstOrNull()?.let { (repo, e) -> "Dépôt injoignable : ${repo.removePrefix("https://")} (${e.toText()})" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                availableError = e.toText()
            } finally {
                refreshing = false
            }
        }
    }

    fun install(ext: AvailableExtension) {
        busy[ext.pkgName] = true
        installErrors.remove(ext.pkgName)
        scope.launch {
            try {
                when (val result = host.install(ext)) {
                    is LoadResult.Success -> Unit
                    is LoadResult.Error -> installErrors[ext.pkgName] = result.reason.toText()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                installErrors[ext.pkgName] = e.toText()
            } finally {
                busy.remove(ext.pkgName)
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 32.dp)) {
        item { Title("Extensions") }
        item {
            Text(
                "Shiro lit les mêmes dépôts que l'application Android. Colle l'adresse d'un dépôt d'extensions anime, celle qui finit par index.min.json.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = ShiroPalette.Mist,
                modifier = Modifier.width(620.dp).padding(top = 6.dp, bottom = 18.dp),
            )
        }
        item { Section("Dépôts") }
        items(repos, key = { "repo:$it" }) { repo ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(repo.removePrefix("https://"), fontSize = 14.sp, color = ShiroPalette.Paper, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { host.removeRepo(repo); available = null }) {
                    Icon(Icons.Filled.Close, contentDescription = "Retirer le dépôt", tint = ShiroPalette.Mist, modifier = Modifier.size(18.dp))
                }
            }
        }
        item {
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = repoInput,
                    onValueChange = { repoInput = it; repoError = null },
                    placeholder = { Text("https://…/index.min.json", color = ShiroPalette.Mist, fontSize = 14.sp) },
                    singleLine = true,
                    isError = repoError != null,
                    modifier = Modifier.width(460.dp),
                )
                Spacer(Modifier.width(12.dp))
                TextButton(
                    enabled = repoInput.isNotBlank(),
                    onClick = {
                        runCatching { host.addRepo(repoInput) }
                            .onSuccess { repoInput = ""; refresh() }
                            .onFailure { repoError = "Ce n'est pas une adresse web." }
                    },
                ) { Text("Ajouter", color = ShiroPalette.Paper, fontWeight = FontWeight.SemiBold) }
            }
            repoError?.let { Text(it, fontSize = 13.sp, color = ShiroPalette.Seal, modifier = Modifier.padding(top = 4.dp)) }
        }

        item { Section("Installées", top = 32.dp) }
        if (installed.isEmpty() && failed.isEmpty()) {
            item { Text("Aucune extension installée.", fontSize = 14.sp, color = ShiroPalette.Mist) }
        }
        items(installed, key = { "installed:${it.pkgName}" }) { ext ->
            ExtensionRow(
                name = ext.name,
                detail = listOf(languageName(ext.lang), "v${ext.versionName}").filter { it.isNotBlank() }.joinToString(", "),
                action = "Désinstaller",
                busy = busy[ext.pkgName] == true,
                onAction = {
                    busy[ext.pkgName] = true
                    scope.launch { host.uninstall(ext.pkgName); busy.remove(ext.pkgName) }
                },
            )
        }
        items(failed, key = { "failed:${it.pkgName}" }) { err ->
            ExtensionRow(
                name = err.pkgName.substringAfterLast('.'),
                detail = err.reason.toText(),
                action = "Supprimer",
                busy = busy[err.pkgName] == true,
                onAction = { scope.launch { host.uninstall(err.pkgName) } },
            )
        }

        item {
            Row(Modifier.padding(top = 32.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Section("Disponibles", top = 0.dp, bottom = 0.dp)
                Spacer(Modifier.width(16.dp))
                if (refreshing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = ShiroPalette.Mist)
                } else if (repos.isNotEmpty()) {
                    TextButton(onClick = ::refresh) { Text(if (available == null) "Charger la liste" else "Actualiser", color = ShiroPalette.Paper) }
                }
            }
        }
        if (repos.isEmpty()) {
            item { Text("Ajoute un dépôt pour voir ses extensions.", fontSize = 14.sp, color = ShiroPalette.Mist) }
        }
        availableError?.let { item { Text(it, fontSize = 13.sp, color = ShiroPalette.Mist, modifier = Modifier.padding(bottom = 8.dp)) } }
        available?.let { list ->
            item {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text("Filtrer par nom ou langue", color = ShiroPalette.Mist, fontSize = 14.sp) },
                    singleLine = true,
                    modifier = Modifier.width(320.dp).padding(bottom = 8.dp),
                )
            }
            val installedVersions = installed.associate { it.pkgName to it.versionCode }
            val shown = list
                .filter { installedVersions[it.pkgName]?.let { code -> it.versionCode > code } ?: true }
                .filter { f -> filter.isBlank() || f.name.contains(filter, true) || f.lang.contains(filter, true) || languageName(f.lang).contains(filter, true) }
                .sortedWith(compareBy({ it.lang != "fr" }, { it.lang != "all" }, { it.lang }, { it.name.lowercase() }))
            if (shown.isEmpty()) item { Text("Rien à installer ici.", fontSize = 14.sp, color = ShiroPalette.Mist) }
            items(shown, key = { "available:${it.pkgName}" }) { ext ->
                val update = ext.pkgName in installedVersions
                ExtensionRow(
                    name = ext.name,
                    detail = installErrors[ext.pkgName]
                        ?: listOfNotNull(languageName(ext.lang), "v${ext.versionName}", if (ext.isNsfw) "pour adultes" else null).joinToString(", "),
                    action = if (update) "Mettre à jour" else "Installer",
                    busy = busy[ext.pkgName] == true,
                    onAction = { install(ext) },
                )
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper)
}

@Composable
private fun Section(text: String, top: androidx.compose.ui.unit.Dp = 0.dp, bottom: androidx.compose.ui.unit.Dp = 8.dp) {
    Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ShiroPalette.Paper, modifier = Modifier.padding(top = top, bottom = bottom))
}

@Composable
private fun ExtensionRow(name: String, detail: String, action: String, busy: Boolean, onAction: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 15.sp, color = ShiroPalette.Paper)
                Text(detail, fontSize = 12.sp, color = ShiroPalette.Mist, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.width(140.dp), contentAlignment = Alignment.CenterEnd) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = ShiroPalette.Mist)
                } else {
                    TextButton(onClick = onAction) { Text(action, color = ShiroPalette.Paper) }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ShiroPalette.InkLine))
    }
}

fun languageName(code: String): String = when (code) {
    "" -> ""
    "all" -> "Toutes langues"
    "other" -> "Autre"
    else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) }.ifBlank { code }
}

package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.util.RemoteImage
import eu.kanade.tachiyomi.data.collection.PickedBanner
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

// Same dialog as on Android; the banner comes from the system file picker. Making a GIF from a
// video needs ffmpeg, which the desktop app does not ship.
@Composable
actual fun CollectionEditDialog(
    initialBannerModel: Any?,
    initialDescription: String,
    onDismiss: () -> Unit,
    onSave: (banner: PickedBanner?, removeBanner: Boolean, description: String) -> Unit,
) {
    var pickedFile by remember { mutableStateOf<File?>(null) }
    var removeBanner by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf(initialDescription) }

    val previewModel: Any? = when {
        removeBanner -> null
        pickedFile != null -> pickedFile
        else -> initialBannerModel
    }
    val hasBanner = previewModel != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Modifier la collection") },
        text = {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (previewModel != null) {
                        RemoteImage(
                            model = previewModel,
                            contentDescription = "Aperçu de la bannière",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(140.dp),
                        )
                    } else {
                        DefaultEntryArtwork(modifier = Modifier.size(72.dp))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            pickImage()?.let {
                                pickedFile = it
                                removeBanner = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "Choisir une bannière (GIF ou Image)",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                    if (hasBanner) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Bannière sélectionnée",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (hasBanner) {
                    TextButton(
                        onClick = {
                            pickedFile = null
                            removeBanner = true
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Supprimer la bannière")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val banner = pickedFile?.let { file ->
                        val ext = file.extension.lowercase().let { if (it == "jpeg") "jpg" else it }
                        PickedBanner(ext) { file.inputStream() }
                    }
                    onSave(banner, removeBanner, description)
                },
            ) {
                Text("Sauvegarder")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler")
            }
        },
    )
}

private fun pickImage(): File? {
    val dialog = FileDialog(null as Frame?, "Choisir une bannière", FileDialog.LOAD).apply {
        setFilenameFilter { _, name -> name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS }
        isVisible = true
    }
    val name = dialog.file ?: return null
    return File(dialog.directory, name)
}

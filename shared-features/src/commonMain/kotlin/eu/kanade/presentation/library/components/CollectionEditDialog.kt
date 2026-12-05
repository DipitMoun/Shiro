package eu.kanade.presentation.library.components

import androidx.compose.runtime.Composable
import eu.kanade.tachiyomi.data.collection.PickedBanner

/** Edits a collection: banner (picked image, or removed) and description. */
@Composable
expect fun CollectionEditDialog(
    initialBannerModel: Any?,
    initialDescription: String,
    onDismiss: () -> Unit,
    onSave: (banner: PickedBanner?, removeBanner: Boolean, description: String) -> Unit,
)

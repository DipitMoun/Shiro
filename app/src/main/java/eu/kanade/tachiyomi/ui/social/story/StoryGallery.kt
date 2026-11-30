package eu.kanade.tachiyomi.ui.social.story

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One photo or video of the phone, as shown in the grid. */
internal data class GalleryItem(
    val uri: android.net.Uri,
    val isVideo: Boolean,
    val durationMs: Long,
    val addedAt: Long,
)

private const val GALLERY_LIMIT = 300

/** What the grid asks for: photos and videos, or the single storage permission before Android 13. */
private fun galleryPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasGalleryAccess(context: Context): Boolean {
    fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    return when {
        // A partial grant ("selected photos only") still lets the grid show those.
        Build.VERSION.SDK_INT >= 34 ->
            (granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO)) ||
                granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

/** The newest photos and videos of the phone, mixed and sorted from the most recent. */
private suspend fun loadGallery(context: Context): List<GalleryItem> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val found = mutableListOf<GalleryItem>()
    runCatching {
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED),
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            var count = 0
            while (cursor.moveToNext() && count < GALLERY_LIMIT) {
                val id = cursor.getLong(0)
                found += GalleryItem(
                    uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                    isVideo = false,
                    durationMs = 0L,
                    addedAt = cursor.getLong(1),
                )
                count++
            }
        }
    }
    runCatching {
        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DURATION),
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            var count = 0
            while (cursor.moveToNext() && count < GALLERY_LIMIT) {
                val id = cursor.getLong(0)
                found += GalleryItem(
                    uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                    isVideo = true,
                    durationMs = cursor.getLong(2),
                    addedAt = cursor.getLong(1),
                )
                count++
            }
        }
    }
    found.sortedByDescending { it.addedAt }.take(GALLERY_LIMIT)
}

/**
 * The media viewer under the two choices of the story composer: a grid of the recent photos and
 * videos of the phone. Tapping one opens the editor with it. Before the permission is given, a
 * panel asks for it; the "Galerie" card above keeps working with the system picker either way.
 */
@Composable
internal fun StoryGallery(onPick: (GalleryItem) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var access by remember { androidx.compose.runtime.mutableStateOf(hasGalleryAccess(context)) }
    var reload by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = hasGalleryAccess(context)
        reload++
    }

    if (!access) {
        Column(
            modifier = modifier.padding(horizontal = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.PhotoLibrary, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(bottom = 12.dp))
            Text(
                "Tes photos et vidéos récentes apparaîtront ici.",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
            Text(
                "Autoriser l'accès",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF4A5CFF))
                    .clickable { launcher.launch(galleryPermissions()) }
                    .padding(horizontal = 22.dp, vertical = 11.dp),
            )
        }
        return
    }

    val items by produceState<List<GalleryItem>?>(null, reload) { value = loadGallery(context) }
    val list = items
    when {
        list == null -> Box(modifier, contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
        }
        list.isEmpty() -> Box(modifier, contentAlignment = Alignment.Center) {
            Text("Aucune photo ni vidéo trouvée.", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
        }
        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(list, key = { it.uri.toString() }) { item -> GalleryCell(item, onPick) }
        }
    }
}

@Composable
private fun GalleryCell(item: GalleryItem, onPick: (GalleryItem) -> Unit) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) { thumbnailOf(context, item) }
    }
    Box(
        Modifier
            .aspectRatio(1f)
            .background(Color.White.copy(alpha = 0.08f))
            .clickable { onPick(item) },
    ) {
        thumb?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (item.isVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(start = 3.dp, end = 7.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(end = 1.dp).size(14.dp))
                Text(durationLabel(item.durationMs), color = Color.White, fontSize = 11.sp)
            }
        }
    }
}

private fun durationLabel(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

private fun thumbnailOf(context: Context, item: GalleryItem): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 29) {
        context.contentResolver.loadThumbnail(item.uri, Size(320, 320), null)
    } else if (!item.isVideo) {
        val id = ContentUris.parseId(item.uri)
        @Suppress("DEPRECATION")
        MediaStore.Images.Thumbnails.getThumbnail(
            context.contentResolver,
            id,
            MediaStore.Images.Thumbnails.MINI_KIND,
            null,
        )
    } else {
        val id = ContentUris.parseId(item.uri)
        @Suppress("DEPRECATION")
        MediaStore.Video.Thumbnails.getThumbnail(
            context.contentResolver,
            id,
            MediaStore.Video.Thumbnails.MINI_KIND,
            null,
        )
    }
}.getOrNull()

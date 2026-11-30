package eu.kanade.presentation.browse

import android.content.Context
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import coil3.asDrawable
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Size
import eu.kanade.tachiyomi.ui.social.home.dominantTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tells [onTint] the colour of the poster the carousel is showing, each time the page changes. The
 * picture comes from the image cache (the card has just loaded it), shrunk before it is read.
 */
@Composable
fun ReportPosterTint(posters: List<String?>, pagerState: PagerState, onTint: (Color?) -> Unit) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val cache = remember(posters, dark) { HashMap<String, Color?>() }
    val report by rememberUpdatedState(onTint)
    LaunchedEffect(posters, dark, pagerState.currentPage) {
        val url = posters.getOrNull(pagerState.currentPage)
        if (url == null) {
            report(null)
            return@LaunchedEffect
        }
        val tint = if (cache.containsKey(url)) cache[url] else posterTint(context, url, dark).also { cache[url] = it }
        report(tint)
    }
}

private suspend fun posterTint(context: Context, url: String, dark: Boolean): Color? = withContext(Dispatchers.IO) {
    runCatching {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(Size(96, 96))
            .allowHardware(false)
            .build()
        val image = context.imageLoader.execute(request).image ?: return@runCatching null
        val bitmap = (image.asDrawable(context.resources) as? android.graphics.drawable.BitmapDrawable)?.bitmap
            ?: return@runCatching null
        dominantTint(bitmap, dark)
    }.getOrNull()
}

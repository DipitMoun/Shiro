package eu.kanade.tachiyomi.source.manga

import android.graphics.drawable.Drawable
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.MangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// Needs the extension manager (Android packages); the portable helpers are in MangaSourceExtensions.kt.
fun MangaSource.icon(): Drawable? = Injekt.get<MangaExtensionManager>().getAppIconForSource(this.id)

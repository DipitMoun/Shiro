package eu.kanade.tachiyomi.ui.browse.catalog

import android.app.Application
import android.content.Context
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

internal actual object AiringCacheStore {
    private fun prefs() =
        Injekt.get<Application>().getSharedPreferences("shiro_airing_cache", Context.MODE_PRIVATE)

    actual fun get(key: String): String? = prefs().getString(key, null)

    actual fun put(key: String, value: String) {
        prefs().edit().putString(key, value).apply()
    }
}

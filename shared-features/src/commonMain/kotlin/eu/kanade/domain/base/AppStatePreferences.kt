package eu.kanade.domain.base

import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

/** "Downloaded only" mode, also read by BasePreferences.downloadedOnly(). */
fun PreferenceStore.downloadedOnlyPreference(): Preference<Boolean> =
    getBoolean(Preference.appStateKey("pref_downloaded_only"), false)

package androidx.preference

import android.content.Context

open class Preference(val context: Context) {
    open var key: String? = null
    open var title: CharSequence? = null
    open var summary: CharSequence? = null
    open var isEnabled: Boolean = true
    open var isVisible: Boolean = true
    open var defaultValue: Any? = null
    open var onPreferenceChangeListener: OnPreferenceChangeListener? = null
    open var onPreferenceClickListener: OnPreferenceClickListener? = null


    fun interface OnPreferenceChangeListener { fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean }
    fun interface OnPreferenceClickListener { fun onPreferenceClick(preference: Preference): Boolean }
}

open class DialogPreference(context: Context) : Preference(context) {
    open var dialogTitle: CharSequence? = null
    open var dialogMessage: CharSequence? = null
}

open class ListPreference(context: Context) : DialogPreference(context) {
    open var entries: Array<CharSequence> = emptyArray()
    open var entryValues: Array<CharSequence> = emptyArray()
    open var value: String? = null
    open fun findIndexOfValue(v: String?): Int = entryValues.indexOfFirst { it.toString() == v }
}

open class MultiSelectListPreference(context: Context) : DialogPreference(context) {
    open var entries: Array<CharSequence> = emptyArray()
    open var entryValues: Array<CharSequence> = emptyArray()
    open var values: Set<String> = emptySet()
}

open class EditTextPreference(context: Context) : DialogPreference(context) {
    open var text: String? = null
}

open class TwoStatePreference(context: Context) : Preference(context) {
    open var isChecked: Boolean = false
}

open class SwitchPreferenceCompat(context: Context) : TwoStatePreference(context)
open class CheckBoxPreference(context: Context) : TwoStatePreference(context)

open class PreferenceScreen(context: Context) : Preference(context) {
    val preferences = mutableListOf<Preference>()
    open fun addPreference(preference: Preference): Boolean = preferences.add(preference)
}

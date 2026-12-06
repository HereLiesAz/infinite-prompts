package com.hereliesaz.infiniteprompts

import android.content.Context

/** Keeps the app's state in private shared preferences under the PWA's `otherwise.*` keys. */
class PreferencesStore(context: Context) : KeyValueStore {
    private val prefs = context.getSharedPreferences("infinite-prompts", Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
}

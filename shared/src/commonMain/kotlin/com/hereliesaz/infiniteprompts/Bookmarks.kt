package com.hereliesaz.infiniteprompts

/**
 * Pages the user saved from the browser (an image generator that is not in [Providers]). https only, newest last, at
 * most [MAX]; stored one per line under [KEY]. Saving a page does not make it a provider: it carries no composer
 * adapter, so nothing is ever sent to it.
 */
class Bookmarks(private val store: KeyValueStore) {
    companion object {
        const val KEY = "bookmarks"
        const val MAX = 20
    }

    fun all(): List<String> = store.get(KEY)?.lines()?.filter { it.startsWith("https://") }.orEmpty()

    /** Saves [url] (without its fragment); false when it is not an https page or is already saved. */
    fun add(url: String?): Boolean {
        val clean = url?.substringBefore('#')?.trim() ?: return false
        if (!clean.startsWith("https://") || clean.length < 10 || '\n' in clean) return false
        val current = all()
        if (clean in current) return false
        store.put(KEY, (current + clean).takeLast(MAX).joinToString("\n"))
        return true
    }

    fun remove(url: String) { store.put(KEY, all().filter { it != url }.joinToString("\n")) }
}

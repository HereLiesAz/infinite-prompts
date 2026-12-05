package com.hereliesaz.infiniteprompts

/**
 * The fixed provider set. Native code is authoritative for destinations: the overlay only names a
 * provider id. URLs and hosts mirror app/providers.mjs and extension/composer.mjs
 * (tests/android-shell.test.mjs checks the URLs and ProvidersTest the hosts).
 */
object Providers {
    data class Provider(val id: String, val url: String, val hosts: Set<String>)

    val all: Map<String, Provider> = listOf(
        Provider("midjourney", "https://www.midjourney.com/imagine", setOf("www.midjourney.com", "midjourney.com")),
        Provider("chatgpt", "https://chatgpt.com/", setOf("chatgpt.com")),
        Provider("gemini", "https://gemini.google.com/app", setOf("gemini.google.com")),
        Provider("flux", "https://dashboard.bfl.ai/", setOf("dashboard.bfl.ai")),
    ).associateBy { it.id }

    /** Every host any provider may serve its composer from; the only origins allowed to message native code. */
    val allOrigins: Set<String> = all.values.flatMap { p -> p.hosts.map { "https://$it" } }.toSet()

    fun get(id: String?): Provider? = all[id]

    /** Sign-in redirects may visit any HTTPS site; nothing else (file, intent, http, javascript) is ever loaded. */
    fun navigable(url: String?): Boolean = url != null && url.startsWith("https://") && !url.substringAfter("https://").substringBefore('/').contains('@')

    fun onProviderHost(provider: Provider, url: String?): Boolean {
        if (url == null || !url.startsWith("https://")) return false
        val host = url.substringAfter("https://").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':').lowercase()
        return host in provider.hosts
    }
}

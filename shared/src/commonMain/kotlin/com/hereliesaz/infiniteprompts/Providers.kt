package com.hereliesaz.infiniteprompts

/**
 * The fixed provider set and destination rules, shared by every client. Destinations are owned by
 * this table, never by the overlay: callers name a provider id and nothing else. The web client's
 * app/providers.mjs and the composer adapters in extension/composer.mjs must agree with it;
 * ProvidersTest (jvm) fails when they drift, until the web client moves onto this module.
 */
object Providers {
    /** [direct] providers receive the exact prompt; the others get [INSTRUCTION] prepended. */
    data class Provider(val id: String, val name: String, val url: String, val hosts: Set<String>, val direct: Boolean)

    const val INSTRUCTION = "Generate an image: "

    val all: Map<String, Provider> = listOf(
        Provider("midjourney", "Midjourney", "https://www.midjourney.com/imagine", setOf("www.midjourney.com", "midjourney.com"), true),
        Provider("chatgpt", "ChatGPT", "https://chatgpt.com/", setOf("chatgpt.com"), false),
        Provider("gemini", "Gemini", "https://gemini.google.com/app", setOf("gemini.google.com"), false),
        Provider("flux", "FLUX", "https://dashboard.bfl.ai/", setOf("dashboard.bfl.ai"), true),
    ).associateBy { it.id }

    /** Every host any provider may serve its composer from; the only origins allowed to message native code. */
    val allOrigins: Set<String> = all.values.flatMap { p -> p.hosts.map { "https://$it" } }.toSet()

    fun get(id: String?): Provider? = all[id]

    /** The exact text sent to a provider for [prompt]; throws for an unknown provider. */
    fun prompt(id: String, prompt: String): String {
        val provider = requireNotNull(all[id]) { "Unknown provider" }
        return if (provider.direct) prompt else INSTRUCTION + prompt
    }

    /** Sign-in redirects may visit any HTTPS site; nothing else (file, intent, http, javascript) is ever loaded. */
    fun navigable(url: String?): Boolean = url != null && url.startsWith("https://") && !url.substringAfter("https://").substringBefore('/').contains('@')

    fun onProviderHost(provider: Provider, url: String?): Boolean {
        if (url == null || !url.startsWith("https://")) return false
        val authority = url.substringAfter("https://").substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
        // Userinfo (`host:pw@evil`) and any port other than the HTTPS default are never the provider's own origin.
        if ('@' in authority) return false
        val port = authority.substringAfter(':', "")
        if (port.isNotEmpty() && port != "443") return false
        return authority.substringBefore(':') in provider.hosts
    }
}

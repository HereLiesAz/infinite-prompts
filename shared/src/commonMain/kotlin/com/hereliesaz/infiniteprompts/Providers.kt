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

    /** The https twin of a plain http link (many sites redirect through http), or null when there is none or it carries userinfo. */
    fun httpsUpgrade(url: String?): String? {
        if (url == null || !url.startsWith("http://")) return null
        val upgraded = "https://" + url.removePrefix("http://")
        return upgraded.takeIf { navigable(it) }
    }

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

/** Decides whether a loaded provider page actually drew anything (measured in the page by [SCRIPT]). */
object PageHealth {
    /** A stock WebView's `; wv` and `Version/x.x` markers get it refused or blanked by Google sign-in and bot checks; drop them. */
    fun browserAgent(raw: String) = raw.replace("; wv", "").replace(Regex(" Version/\\d+\\.\\d+"), "")

    /** Evaluates to a JSON string `{"t":visibleTextLength,"e":elementCount}`. Read-only; changes nothing in the page. */
    const val SCRIPT = "(function(){var b=document.body;return JSON.stringify({t:b?(b.innerText||'').trim().length:0,e:b?b.querySelectorAll('*').length:0})})()"

    /** Blank: nothing readable and almost no elements. Unparseable or missing measurements count as blank. */
    fun isBlank(json: String?): Boolean {
        val raw = json?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"") ?: return true
        fun num(key: String): Int? = Regex("\"$key\":(\\d+)").find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val text = num("t") ?: return true
        val elements = num("e") ?: return true
        return text == 0 && elements < 8
    }
}

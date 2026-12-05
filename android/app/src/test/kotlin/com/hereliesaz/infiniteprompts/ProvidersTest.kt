package com.hereliesaz.infiniteprompts

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ProvidersTest {
    private val repo = File("../..").canonicalFile

    @Test fun navigationIsHttpsOnlyWithoutCredentials() {
        assertTrue(Providers.navigable("https://accounts.google.com/signin"))
        for (bad in listOf("http://chatgpt.com/", "file:///etc/passwd", "intent://x#Intent;end", "javascript:alert(1)", "content://x", "https://user@evil.example/", null))
            assertFalse(bad.toString(), Providers.navigable(bad))
    }

    @Test fun providerHostMatchingIsExact() {
        val chatgpt = Providers.get("chatgpt")!!
        assertTrue(Providers.onProviderHost(chatgpt, "https://chatgpt.com/c/1?x=1"))
        assertTrue(Providers.onProviderHost(chatgpt, "https://CHATGPT.com:443/"))
        for (bad in listOf("https://chatgpt.com.evil.example/", "https://evilchatgpt.com/", "http://chatgpt.com/", "https://evil.example/?https://chatgpt.com/", null))
            assertFalse(bad.toString(), Providers.onProviderHost(chatgpt, bad))
    }

    /** The native table must equal the web table and the composer adapters, or the shell would drift from the overlay. */
    @Test fun matchesWebProviderTableAndComposerHosts() {
        val web = File(repo, "app/providers.mjs").readText()
        val composer = File(repo, "extension/composer.mjs").readText()
        assertEquals(setOf("midjourney", "chatgpt", "gemini", "flux"), Providers.all.keys)
        for (p in Providers.all.values) {
            assertTrue("${p.id} url", web.contains("${p.id}:{name:") && web.contains("url:'${p.url}'"))
            val line = composer.lines().first { it.trim().startsWith("${p.id}:{hosts:") }
            val hosts = Regex("hosts:\\[([^\\]]*)\\]").find(line)!!.groupValues[1].split(',').map { it.trim().trim('\'') }.toSet()
            assertEquals("${p.id} hosts", hosts, p.hosts)
        }
    }
}

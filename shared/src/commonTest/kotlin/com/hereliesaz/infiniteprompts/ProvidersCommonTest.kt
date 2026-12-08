package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProvidersCommonTest {
    @Test fun navigationIsHttpsOnlyWithoutCredentials() {
        assertTrue(Providers.navigable("https://accounts.google.com/signin"))
        for (bad in listOf("http://chatgpt.com/", "file:///etc/passwd", "intent://x#Intent;end", "javascript:alert(1)", "content://x", "https://user@evil.example/", null))
            assertFalse(Providers.navigable(bad), bad.toString())
    }

    @Test fun plainHttpIsUpgradedNotDropped() {
        kotlin.test.assertEquals("https://chatgpt.com/auth?x=1", Providers.httpsUpgrade("http://chatgpt.com/auth?x=1"))
        for (none in listOf("https://chatgpt.com/", "http://user@evil.example/", "intent://x#Intent;end", "file:///etc/passwd", null))
            kotlin.test.assertNull(Providers.httpsUpgrade(none), none.toString())
    }

    @Test fun theProviderTableMatchesIndependentlyWrittenLiterals() {
        // Hard-coded on purpose: the drift tests compare copies to Providers.all, so a coordinated wrong edit would pass them.
        val expected = mapOf(
            "midjourney" to listOf("Midjourney", "https://www.midjourney.com/imagine"),
            "chatgpt" to listOf("ChatGPT", "https://chatgpt.com/"),
            "gemini" to listOf("Gemini", "https://gemini.google.com/app"),
            "flux" to listOf("FLUX", "https://dashboard.bfl.ai/"),
        )
        assertEquals(expected.keys, Providers.all.keys)
        for ((id, fields) in expected) assertEquals(fields, Providers.get(id)!!.let { listOf(it.name, it.url) }, id)
    }

    @Test fun providerHostMatchingIsExact() {
        val chatgpt = Providers.get("chatgpt")!!
        assertTrue(Providers.onProviderHost(chatgpt, "https://chatgpt.com/c/1?x=1"))
        assertTrue(Providers.onProviderHost(chatgpt, "https://CHATGPT.com:443/"))
        for (bad in listOf("https://chatgpt.com.evil.example/", "https://evilchatgpt.com/", "http://chatgpt.com/", "https://evil.example/?https://chatgpt.com/", "https://chatgpt.com:8443/", "https://chatgpt.com:pw@evil.example/", "https://chatgpt.com@evil.example/", null))
            assertFalse(Providers.onProviderHost(chatgpt, bad), bad.toString())
    }

    @Test fun directProvidersReceiveTheExactPromptAndOthersTheInstruction() {
        assertEquals("Example.", Providers.prompt("midjourney", "Example."))
        assertEquals("Example.", Providers.prompt("flux", "Example."))
        assertEquals("Generate an image: Example.", Providers.prompt("chatgpt", "Example."))
        assertEquals("Generate an image: Example.", Providers.prompt("gemini", "Example."))
        assertFailsWith<IllegalArgumentException> { Providers.prompt("bing", "x") }
    }

    @Test fun originsCoverEveryHostOverHttpsOnly() {
        assertTrue(Providers.allOrigins.all { it.startsWith("https://") })
        assertEquals(Providers.all.values.sumOf { it.hosts.size }, Providers.allOrigins.size)
    }
}

class PageHealthTest {
    @kotlin.test.Test fun blankPagesAreDetected() {
        kotlin.test.assertTrue(PageHealth.isBlank("\"{\\\"t\\\":0,\\\"e\\\":2}\""))
        kotlin.test.assertTrue(PageHealth.isBlank(null))
        kotlin.test.assertTrue(PageHealth.isBlank("null"))
        kotlin.test.assertTrue(!PageHealth.isBlank("\"{\\\"t\\\":120,\\\"e\\\":340}\""))
        kotlin.test.assertTrue(!PageHealth.isBlank("{\"t\":0,\"e\":50}"))
    }

    @kotlin.test.Test fun agentLosesWebViewMarkers() {
        val raw = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/126.0.0.0 Mobile Safari/537.36"
        val ua = PageHealth.browserAgent(raw)
        kotlin.test.assertTrue("wv" !in ua && "Version/" !in ua && "Chrome/126.0.0.0" in ua)
    }
}

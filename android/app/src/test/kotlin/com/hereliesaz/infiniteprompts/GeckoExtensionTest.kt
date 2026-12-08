package com.hereliesaz.infiniteprompts

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The built-in Firefox extension must match the provider list and the host's native-messaging name, or the composer silently never connects. */
class GeckoExtensionTest {
    private val dir = File("gecko-ext")

    @Test fun contentScriptMatchesTheProviderOrigins() {
        val manifest = JSONObject(File(dir, "manifest.json").readText())
        val matches = manifest.getJSONArray("content_scripts").getJSONObject(0).getJSONArray("matches")
        val actual = (0 until matches.length()).map { matches.getString(it) }.toSet()
        assertEquals(Providers.allOrigins.map { "$it/*" }.toSet(), actual)
    }

    @Test fun contentScriptConnectsToTheHostsPort() {
        assertTrue(File(dir, "content.js").readText().contains("connectNative(\"${GeckoProviderHost.NATIVE_APP}\")"))
    }

    @Test fun manifestRequestsNativeMessaging() {
        val perms = JSONObject(File(dir, "manifest.json").readText()).getJSONArray("permissions").toString()
        assertTrue(perms.contains("nativeMessaging") && perms.contains("nativeMessagingFromContent"))
    }
}

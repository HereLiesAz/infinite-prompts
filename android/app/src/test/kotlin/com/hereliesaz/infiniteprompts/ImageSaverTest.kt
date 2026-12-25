package com.hereliesaz.infiniteprompts

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ImageSaverTest {
    private class Hop(url: URL, private val code: Int, private val location: String?) : HttpURLConnection(url) {
        val sent = HashMap<String, String>()
        override fun setRequestProperty(key: String, value: String) { sent[key] = value }
        override fun getResponseCode() = code
        override fun getHeaderField(name: String) = location.takeIf { name == "Location" }
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    private fun follow(vararg routes: Pair<String, Pair<Int, String?>>): Pair<List<Hop>, () -> HttpURLConnection> {
        val hops = ArrayList<Hop>()
        return hops to {
            ImageSaver.open(routes.first().first, "agent", { url -> Hop(url, routes.toMap().getValue(url.toString()).first, routes.toMap().getValue(url.toString()).second).also(hops::add) }) { url ->
                "session=secret".takeIf { url.startsWith("https://provider.test/") }
            }
        }
    }

    @Test fun cookiesStayWithTheirOwnAddressAcrossARedirect() {
        val (hops, run) = follow("https://provider.test/i.png" to (302 to "https://cdn.test/i.png"), "https://cdn.test/i.png" to (200 to null))
        run()
        assertEquals("session=secret", hops[0].sent["Cookie"])
        assertEquals(null, hops[1].sent["Cookie"])
    }

    @Test fun aRedirectOffHttpsIsRefused() {
        val (_, run) = follow("https://provider.test/i.png" to (302 to "http://cdn.test/i.png"))
        assertThrows(IOException::class.java) { run() }
    }
}

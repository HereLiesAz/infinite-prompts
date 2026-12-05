package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The web client and the composer adapters still carry copies of the provider table; they must equal this module's. */
class ProvidersDriftTest {
    private val repo = File("..").canonicalFile

    @Test fun matchesWebProviderTableAndComposerHosts() {
        val web = File(repo, "app/providers.mjs").readText()
        val composer = File(repo, "extension/composer.mjs").readText()
        assertEquals(setOf("midjourney", "chatgpt", "gemini", "flux"), Providers.all.keys)
        assertEquals(Providers.all.size, Regex("\\n  \\w+:\\{name:").findAll(web).count())
        for (p in Providers.all.values) {
            assertTrue(web.contains("${p.id}:{name:'${p.name}',url:'${p.url}',direct:${p.direct}}"), "${p.id} web entry")
            val line = composer.lines().first { it.trim().startsWith("${p.id}:{hosts:") }
            val hosts = Regex("hosts:\\[([^\\]]*)\\]").find(line)!!.groupValues[1].split(',').map { it.trim().trim('\'') }.toSet()
            assertEquals(hosts, p.hosts, "${p.id} hosts")
        }
    }

    @Test fun extensionCopyIsIdenticalToTheWebCopy() {
        assertEquals(File(repo, "app/providers.mjs").readText(), File(repo, "extension/providers.mjs").readText())
    }
}

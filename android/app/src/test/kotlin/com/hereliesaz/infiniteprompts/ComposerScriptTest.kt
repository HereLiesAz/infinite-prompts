package com.hereliesaz.infiniteprompts

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ComposerScriptTest {
    private val source = File("../../extension/composer.mjs").readText()

    @Test fun promptIsAQuotedLiteralNotCode() {
        val hostile = "x\"); fetch('https://evil.example'); (\"\n</script>"
        val script = ComposerScript.build(source, "chatgpt", hostile, submit = true, probe = false, id = "r-1")
        assertTrue(script.contains(org.json.JSONObject.quote(hostile)))
        assertFalse("no raw break-out", script.contains("\"x\"); fetch"))
        assertTrue(script.contains("fillAndMaybeSubmit(adapters[\"chatgpt\"],"))
        assertTrue(script.contains(",true,false)"))
    }

    @Test fun probeNeverSubmits() {
        val script = ComposerScript.build(source, "gemini", "", submit = false, probe = true, id = "r-2")
        assertTrue(script.contains(",false,true)"))
    }

    @Test fun exportsAreStrippedSoItRunsAsAScript() {
        val script = ComposerScript.build(source, "flux", "p", submit = true, probe = false, id = "r-3")
        assertFalse(Regex("(^|\\n)\\s*export ").containsMatchIn(script))
        assertTrue(script.contains("window.__infiniteHost.postMessage"))
    }

    @Test fun rejectsUnknownProviderOversizePromptAndChangedSource() {
        assertThrows(IllegalArgumentException::class.java) { ComposerScript.build(source, "evil", "p", true, false, "r") }
        assertThrows(IllegalArgumentException::class.java) { ComposerScript.build(source, "flux", "x".repeat(8001), true, false, "r") }
        assertThrows(IllegalArgumentException::class.java) { ComposerScript.build("function other(){}", "flux", "p", true, false, "r") }
    }
}

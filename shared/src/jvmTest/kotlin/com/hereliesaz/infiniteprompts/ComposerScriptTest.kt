package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComposerScriptTest {
    private val source = File("../extension/composer.mjs").readText()

    @Test fun promptIsAQuotedLiteralNotCode() {
        val hostile = "x\"); fetch('https://evil.example'); (\"\n</script>"
        val script = ComposerScript.build(source, "chatgpt", hostile, submit = true, probe = false, id = "r-1")
        assertTrue(script.contains(ComposerScript.quote(hostile)))
        assertFalse(script.contains("\"x\"); fetch"), "no raw break-out")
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

    /** Pins the literal's escapes (the hostile characters stay inside one JavaScript string). */
    @Test fun quoteEscapesHostileCharacters() {
        assertEquals("\"a\\\"b\\\\c<\\/d\\/e\\n\\t\\u0001\\u2028\"", ComposerScript.quote("a\"b\\c</d/e\n\t\u0001\u2028"))
    }

    @Test fun rejectsUnknownProviderOversizePromptAndChangedSource() {
        assertFailsWith<IllegalArgumentException> { ComposerScript.build(source, "evil", "p", true, false, "r") }
        assertFailsWith<IllegalArgumentException> { ComposerScript.build(source, "flux", "x".repeat(8001), true, false, "r") }
        assertFailsWith<IllegalArgumentException> { ComposerScript.build("function other(){}", "flux", "p", true, false, "r") }
    }
    @Test fun selectedPointIsAQuotedLiteralAndCannotBeOutOfBounds() {
        val target = ComposerTarget(0.25, 0.75, "a\"b")
        assertEquals("{\"x\":0.25,\"y\":0.75,\"key\":\"a\\\"b\"}", target.asJson())
        val script = ComposerScript.build(source, "gemini", "", submit = false, probe = true, id = "r-target", target = target)
        assertTrue(script.contains(",false,true," + target.asJson() + ")"))
        assertFailsWith<IllegalArgumentException> { ComposerTarget(-0.1, 0.5) }
        assertFailsWith<IllegalArgumentException> { ComposerTarget(0.5, 1.0) }
        assertFailsWith<IllegalArgumentException> { ComposerTarget(Double.NaN, 0.5) }
    }
}

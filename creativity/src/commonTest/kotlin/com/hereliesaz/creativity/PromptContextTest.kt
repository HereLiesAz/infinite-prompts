package com.hereliesaz.creativity

import kotlin.test.*

class PromptContextTest {
    private val definitions = "threshold\tA state change that happens only once a level is crossed.\nbuffering\tA reserve that absorbs variation."
    private val lexicon = "# header\nthreshold\ts\tlimen|threshold|doorway\tc\toverleap|exceed\nbuffering\ts\tbuffer|reservoir\t\t"
    private val norms = "threshold\t3.9\nlimen\t1.2\ndoorway\t3.1\nexceed\t4.2\noverleap\t1.0"
    private val gap = StructuralGap(ConceptNode("a"), ConceptNode("b"), 1.0, 0.0, listOf("threshold", "buffering"), null, true)

    @Test fun withoutContextThePromptIsUnchanged() {
        val plain = synthesisPrompt(gap, SynthesisMode.PROBLEM_SOLVING)
        assertEquals(plain, synthesisPrompt(gap, SynthesisMode.PROBLEM_SOLVING, "chiasmus", null))
        assertEquals(plain, synthesisPrompt(gap, SynthesisMode.PROBLEM_SOLVING, "chiasmus", PromptContext()))
        assertTrue(plain.endsWith("Shared mechanisms: threshold; buffering"))
    }

    @Test fun imagePremiseGetsMeaningsButNeverWordLists() {
        val text = synthesisPrompt(gap, SynthesisMode.IMAGE_PREMISE, context = PromptContext(definitions, lexicon, norms))
        assertTrue("Mechanism meanings:\n- threshold: A state change" in text)
        assertTrue("- buffering: A reserve" in text)
        assertFalse("Lexical material" in text)
        assertFalse("doorway" in text || "reservoir" in text)
    }

    @Test fun textModesAddLexicalMaterialMostFamiliarFirst() {
        val text = synthesisPrompt(gap, SynthesisMode.CREATIVE_WRITING, context = PromptContext(definitions, lexicon, norms))
        assertTrue("- threshold: threshold, doorway, limen; verbs: exceed, overleap" in text, text)
        assertTrue("- buffering: buffer, reservoir" in text)
    }

    @Test fun withoutNormsWordsKeepTheirOriginalOrder() {
        val text = PromptContext("", lexicon, "").blocks(listOf("threshold"), SynthesisMode.PROBLEM_SOLVING)
        assertTrue("- threshold: limen, threshold, doorway; verbs: overleap, exceed" in text)
    }

    @Test fun blocksDescribeAtMostFourMechanisms() {
        val many = (1..6).map { "m$it" }
        val ctx = PromptContext(many.joinToString("\n") { "$it\tmeaning $it" })
        val out = ctx.blocks(many, SynthesisMode.IMAGE_PREMISE)
        assertTrue("m4" in out && "m5" !in out && "m6" !in out)
        assertEquals(4, out.lines().count { it.startsWith("- m") }, out)
        assertEquals("", PromptContext(definitions).blocks(listOf("unknown"), SynthesisMode.IMAGE_PREMISE))
    }

    private val idioms = "# header\nbuy time\tto delay; stall\tthreshold:0.55|buffering:0.50\nweak one\t\tthreshold:0.30\nrun out\tto exhaust\tbuffering:0.45\nno meaning\t\tthreshold:0.41"

    @Test fun idiomsReachOnlyTheWritingModesAboveTheCosineCutoffBestFirst() {
        val ctx = PromptContext(idioms = idioms)
        val creative = ctx.blocks(listOf("threshold", "buffering"), SynthesisMode.CREATIVE_WRITING)
        assertTrue("- threshold: \"buy time\" (to delay); \"no meaning\"" in creative, creative)
        assertTrue("- buffering: \"buy time\" (to delay); \"run out\" (to exhaust)" in creative, creative)
        assertFalse("weak one" in creative)
        assertTrue("cosine >= 0.4" in creative)
        assertTrue(ctx.blocks(listOf("threshold"), SynthesisMode.RHETORICAL_REFRAME).contains("Idioms"))
        assertEquals("", ctx.blocks(listOf("threshold"), SynthesisMode.IMAGE_PREMISE))
        assertEquals("", ctx.blocks(listOf("threshold"), SynthesisMode.PROBLEM_SOLVING))
    }

    @Test fun cutoffIsConfigurableAndMissingIdiomsAddNothing() {
        assertFalse("no meaning" in PromptContext(idioms = idioms, idiomMinCosine = 0.5).blocks(listOf("threshold"), SynthesisMode.CREATIVE_WRITING))
        assertEquals("", PromptContext().blocks(listOf("threshold"), SynthesisMode.CREATIVE_WRITING))
    }

    @Test fun oneIdiomFillsOnlyOneSlot() {
        val idioms = "anyone's call\tfirst\tb:0.9\nAnyone's call\tsecond\tb:0.8\ncoin toss\tthird\tb:0.7"
        val block = PromptContext(idioms = idioms).blocks(listOf("b"), SynthesisMode.CREATIVE_WRITING)
        assertEquals(1, Regex("anyone's call", RegexOption.IGNORE_CASE).findAll(block).count())
        assertTrue("coin toss" in block)
    }
}

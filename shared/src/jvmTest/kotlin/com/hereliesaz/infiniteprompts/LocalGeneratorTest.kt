package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The generation loop against a scripted decoder: stop token, token budget, three attempts, no silent fallback. */
class LocalGeneratorTest {
    private val tokenizer = Lfm3Tokenizer(
        File("../vendor/lfm3/tokenizer.json").listFiles { f -> f.name.endsWith(".part") }!!.sortedBy { it.name }.joinToString("") { it.readText() },
    )
    private val stop = tokenizer.idOf("<|im_end|>")
    private val vocab = 70_000

    private class Script(val tokens: List<Int>, val vocab: Int, val stop: Int) : Decoder {
        var i = 0; var closed = false
        private fun logits(id: Int) = FloatArray(vocab).also { it[id] = 50f }
        override fun prefill(ids: IntArray): FloatArray = logits(tokens[i++])
        override fun step(id: Int): FloatArray = logits(tokens.getOrElse(i++) { stop })
        override fun close() { closed = true }
    }

    private val greedy = SamplingParams(temperature = 1.0, topK = 1, repetitionPenalty = 1.0, maxNewTokens = 40)
    private val input = LocalInput(null, emptyList(), emptyList(), emptyList())
    private fun gen(sessions: MutableList<Script>, text: List<Int>, params: SamplingParams = greedy) =
        LocalGenerator(tokenizer, { Script(text, vocab, stop).also(sessions::add) }, { 0.0 }, params, stop)

    @Test fun returnsTheFirstUsablePremiseAndClosesTheSession() = runTest {
        val sessions = ArrayList<Script>()
        val text = tokenizer.encode("A lighthouse keeper who mails the sea its own weather reports.") + stop
        val out = gen(sessions, text).generate(input, "lfm", "")
        assertEquals("A lighthouse keeper who mails the sea its own weather reports.", out)
        assertEquals(1, sessions.size)
        assertTrue(sessions.all { it.closed })
    }

    @Test fun threeUnusableAttemptsFailLoudly() = runTest {
        val sessions = ArrayList<Script>()
        assertFailsWith<IllegalStateException> { gen(sessions, listOf(stop)).generate(input, "lfm", "") }
        assertEquals(3, sessions.size, "one fresh session per attempt")
        assertTrue(sessions.all { it.closed })
    }

    @Test fun theTokenBudgetBoundsEveryAttempt() = runTest {
        val sessions = ArrayList<Script>()
        val endless = List(200) { tokenizer.encode("a").first() }
        assertFailsWith<IllegalStateException> { gen(sessions, endless, greedy.copy(maxNewTokens = 5)).generate(input, "lfm", "") }
        assertTrue(sessions.all { it.i <= 6 }, sessions.map { it.i }.toString())
    }
    @Test fun signedReasonsAreContextDataAndClearedFeedbackDisappears() {
        val ratings = listOf(Rating("A paradox.", -1, "Too literal."), Rating("An impossibility.", 1, "Conceptual ambiguity."))
        val content = kotlinx.serialization.json.Json.parseToJsonElement(
            LocalPrompt.userContent("lfm", "", null, listOf("An impossibility."), listOf("A paradox."), emptyList(), ratings)
        ) as kotlinx.serialization.json.JsonObject
        val rows = content["feedbackReasons"] as kotlinx.serialization.json.JsonArray
        assertEquals(kotlinx.serialization.json.Json.parseToJsonElement("""[{"premise":"An impossibility.","liked":true,"reason":"Conceptual ambiguity."},{"premise":"A paradox.","liked":false,"reason":"Too literal."}]"""), rows)
        val cleared = kotlinx.serialization.json.Json.parseToJsonElement(
            LocalPrompt.userContent("lfm", "", null, emptyList(), emptyList(), emptyList())
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(null, cleared["feedbackReasons"])
        assertEquals(null, cleared["feedbackTask"])
    }
}

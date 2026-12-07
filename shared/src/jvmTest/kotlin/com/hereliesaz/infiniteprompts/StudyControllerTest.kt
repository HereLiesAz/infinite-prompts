package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The study screen's logic against the real catalog and a scripted model. */
class StudyControllerTest {
    private val dir = File("../creativity/data/graph")
    private fun engine() = GraphEngine(GraphCatalog(File(dir, "concept-rows.tsv").readText(), File(dir, "definitions.tsv").readText(), File(dir, "embeddings.tsv").readText(), File(dir, "embeddings.json").readText()))

    private class MapStore(val map: MutableMap<String, String> = HashMap()) : KeyValueStore {
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String) { map[key] = value }
    }

    private class Fake : WorkspaceTransport {
        val checks = ArrayList<String>()
        override fun open(provider: String) {}
        override fun close() {}
        override fun lock() {}
        override fun check(requestId: String, provider: String) { checks.add(requestId) }
        override fun send(requestId: String, provider: String, prompt: String) {}
        override fun setExpanded(expanded: Boolean) {}
    }

    private class Rig(val test: TestScope) {
        val fake = Fake()
        var n = 0
        val c = PromptController(test.backgroundScope, fake, { "r${++n}" }, MapStore(), run { var s = 5L; { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; s / 4294967296.0 } })
        val study = StudyController(c) { "id${++n}" }
        suspend fun authorize(): Int {
            c.workspace.open("flux"); c.workspace.onEvent(WorkspaceEvent.Ready("flux", true))
            val confirm = test.async { c.workspace.confirm() }; test.runCurrent()
            c.workspace.onEvent(WorkspaceEvent.Result(fake.checks.last(), true, "ready", "ok")); confirm.await()
            return assertNotNull(c.workspace.session())
        }
    }

    private suspend fun Rig.run(count: String = "2", seed: String = "481", images: String = "17,47,89", provider: String = "Local", version: String = "checkpoint A", settings: String = """{"aspect_ratio":"1:1"}""") =
        study.start(count, seed, images, provider, version, settings)

    @Test fun aFourArmStudyRunsOnTheRealGraphAndExportsBothFiles() = runTest {
        val r = Rig(this); r.authorize()
        r.c.graph = engine()
        var served = 0
        r.c.engine = InferenceEngine { input, mode, _ -> assertEquals("lfm", mode); "Study premise number ${++served} about a ${input.gap?.anchor ?: "plain"} thing." }
        r.c.setPremise("rated"); r.c.vote(1)
        r.run()
        val s = r.study.state.value
        assertEquals("", s.message.takeIf { s.blind == null }.orEmpty(), s.message)
        assertEquals(8, s.blind!!.getValue("prompts").jsonArray.size)
        assertEquals(0, s.key!!.getValue("failures").jsonArray.size, s.key.toString())
        assertTrue(s.message.contains("8 successful prompts") && s.message.contains("Planned images: 24"), s.message)
        assertTrue(r.study.blindText()!!.endsWith("\n") && r.study.keyText()!!.contains("assignments"))
        assertTrue(!s.blind.toString().contains("anchor") && !s.blind.toString().contains("arm"), "the blind packet must not reveal a source")
        // A study never writes the user's own history or ratings.
        assertEquals(emptyList(), r.c.associationSnapshot())
    }

    @Test fun refusesWithoutASessionTheModelTheGraphOrFeedbackAndKeepsThePreviousResult() = runTest {
        val r = Rig(this)
        r.run(); assertTrue(r.study.state.value.message.contains("Sign in"))
        r.authorize()
        r.run(); assertTrue(r.study.state.value.message.contains("not installed"))
        r.c.engine = InferenceEngine { _, _, _ -> "x" }
        r.run(); assertTrue(r.study.state.value.message.contains("graph is not loaded"))
        r.c.graph = engine()
        r.run(); assertTrue(r.study.state.value.message.contains("Rate some existing prompts"), r.study.state.value.message)
        assertNull(r.study.state.value.blind)
        for ((field, call) in listOf<Pair<String, suspend () -> Unit>>(
            "integer seeds" to { r.run(images = "17,x") },
            "JSON object" to { r.run(settings = "[1]") },
            "JSON object" to { r.run(settings = "{") },
            "1–20" to { r.run(count = "0") },
            "1–20" to { r.run(count = "abc") },
        )) { call(); assertTrue(r.study.state.value.message.contains(field), "$field: ${r.study.state.value.message}") }
        assertEquals(false, r.study.state.value.running)
    }

    @Test fun aSessionChangeDiscardsTheRunAndKeepsTheLastResult() = runTest {
        val r = Rig(this); r.authorize(); r.c.graph = engine()
        r.c.setPremise("rated"); r.c.vote(1)
        var n = 0
        r.c.engine = InferenceEngine { _, _, _ -> "Premise ${++n} of a very particular kind." }
        r.run(count = "1")
        val first = assertNotNull(r.study.state.value.blind)
        r.c.engine = InferenceEngine { _, _, _ -> r.c.workspace.closeBrowser(); "late ${++n}" }
        r.run(count = "1")
        assertTrue(r.study.state.value.message.contains("session changed"), r.study.state.value.message)
        assertEquals(first, r.study.state.value.blind)
    }
}

package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The structural modes: the real catalog, the real ranking, JavaScript parity for selection, and the controller path. */
class GraphModesTest {
    private val dir = File("../creativity/data/graph")
    private fun catalog() = GraphCatalog(File(dir, "concept-rows.tsv").readText(), File(dir, "definitions.tsv").readText(), File(dir, "embeddings.tsv").readText(), File(dir, "embeddings.json").readText())
    private fun engine() = GraphEngine(catalog())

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

    @Test fun theCommittedCatalogLoadsAndRanksEveryPair() {
        val ranked = engine().rank(emptyList())
        assertTrue(ranked.size > 100, "ranked ${ranked.size}")
        assertTrue(ranked.zipWithNext().all { (a, b) -> a.novelty >= b.novelty }, "best first")
        assertTrue(ranked.all { it.observed == 0 && it.bridges.isNotEmpty() && it.semanticDistance in 0.0..2.0 })
    }

    @Test fun aTamperedCatalogIsRejectedWhole() {
        val rows = File(dir, "embeddings.tsv").readText().lines().filter { it.isNotEmpty() }
        val meta = File(dir, "embeddings.json").readText()
        fun build(r: List<String>, m: String = meta) = GraphCatalog(File(dir, "concept-rows.tsv").readText(), File(dir, "definitions.tsv").readText(), r.joinToString("\n"), m)
        assertFailsWith<IllegalArgumentException> { build(rows.drop(1)) }
        assertFailsWith<IllegalArgumentException> { build(listOf(rows[0].substringBefore('\t') + "\t" + rows[0].substringAfter('\t').substringBeforeLast(',')) + rows.drop(1)) }
        assertFailsWith<IllegalArgumentException> { build(rows, meta.replace("8b3219a9", "00000000")) }
        assertFailsWith<IllegalArgumentException> { build(listOf(rows[0], rows[0]) + rows.drop(2)) }
    }

    @Test fun selectionMatchesTheJavaScriptGolden() {
        val golden = Json.parseToJsonElement(File("../tests/fixtures/graph-select-golden.json").readText()).jsonObject
        val ranked = golden.getValue("ranked").jsonArray.map { r -> r.jsonObject.let { RankedPair(it.getValue("anchor").jsonPrimitive.content, it.getValue("remote").jsonPrimitive.content, it.getValue("novelty").jsonPrimitive.content.toDouble(), it.getValue("observed").jsonPrimitive.content.toInt(), it.getValue("bridges").jsonArray.map { b -> b.jsonPrimitive.content }, 0.5) } }
        for (case in golden.getValue("cases").jsonArray.map { it.jsonObject }) {
            val history = case.getValue("history").jsonArray.map { h -> h.jsonObject.let { Association(it.getValue("core").jsonPrimitive.content, it.getValue("anchor").jsonPrimitive.content, it.getValue("remote").jsonPrimitive.content, it.getValue("bridges").jsonArray.map { b -> b.jsonPrimitive.content }) } }
            val ratings = case.getValue("ratings").jsonArray.map { r -> r.jsonObject.let { Rating(it.getValue("core").jsonPrimitive.content, it.getValue("vote").jsonPrimitive.content.toInt()) } }
            val draws = case.getValue("draws").jsonArray.map { it.jsonPrimitive.content.toDouble() }.iterator()
            val picked = GraphEngine.select(ranked, history, ratings) { draws.next() }
            val want = case.getValue("picked").jsonObject
            assertEquals(want.getValue("anchor").jsonPrimitive.content to want.getValue("remote").jsonPrimitive.content, picked.anchor to picked.remote, case.getValue("name").jsonPrimitive.content)
        }
    }

    @Test fun selectionNeverPicksAnOverusedPairWhileFreshOnesExist() {
        val ranked = listOf(RankedPair("a", "b", 1.0, 3, listOf("m"), 0.5), RankedPair("c", "d", 0.1, 0, listOf("m"), 0.5))
        repeat(20) { i -> assertEquals("c", GraphEngine.select(ranked, emptyList(), emptyList()) { (i % 10) / 10.0 }.anchor) }
        assertFailsWith<IllegalStateException> { GraphEngine.select(emptyList(), emptyList(), emptyList()) { 0.5 } }
    }

    @Test fun historyRoundTripsAndDropsUnknownIds() {
        val cat = catalog()
        val id = cat.known.first { it !in cat.mechanisms }; val other = cat.known.last { it !in cat.mechanisms }; val mech = cat.mechanisms.first()
        val gap = Gap(id, other, listOf(mech), 0.4, cat.revision)
        val history = GraphEngine.remember(GraphEngine.remember(emptyList(), "one", gap), "two", gap)
        assertEquals(listOf("two", "one"), history.map { it.core })
        assertEquals(history, GraphEngine.loadHistory(GraphEngine.toJson(history), cat))
        assertEquals(1, GraphEngine.remember(history, "one", gap).count { it.core == "one" })
        val bad = Json.parseToJsonElement("""[{"core":"x","anchor":"nope","remote":"$other","bridges":["$mech"]},{"core":"y","anchor":"$id","remote":"$other","bridges":["not a mechanism"]}]""")
        assertEquals(emptyList(), GraphEngine.loadHistory(bad, cat))
        // One corrupt row loses itself, not the history around it.
        val mixed = Json.parseToJsonElement("""[{"core":"x","anchor":"$id","remote":"$other","bridges":[7]},{"core":"y","anchor":"$id","remote":"$other","bridges":["$mech"]}]""")
        assertEquals(listOf("y"), GraphEngine.loadHistory(mixed, cat).map { it.core })
    }

    @Test fun theGapInstructionCarriesMeaningsOnly() {
        val e = engine()
        val gap = e.next(emptyList(), emptyList()) { 0.5 }
        assertTrue(gap.instruction!!.isNotEmpty() && gap.bridges.isNotEmpty() && gap.embeddingRevision == GraphCatalog.REVISION)
        assertTrue(gap.bridges.any { b -> e.catalog.definitions[b]?.let { gap.instruction!!.contains(it) } == true }, "a mechanism meaning is in the instruction")
    }

    @Test fun everyModelModeGeneratesFromAGapAndRecordsItOnlyOnSuccess() = runTest {
        for (mode in listOf("lfm", "hybrid", "adaptive")) {
            val store = MapStore(); val fake = Fake()
            var n = 0
            val c = PromptController(backgroundScope, fake, { "r${++n}" }, store, run { var s = 11L; { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; s / 4294967296.0 } })
            c.workspace.open("flux"); c.workspace.onEvent(WorkspaceEvent.Ready("flux", true))
            val confirm = async { c.workspace.confirm() }; runCurrent()
            c.workspace.onEvent(WorkspaceEvent.Result(fake.checks.last(), true, "ready", "ok")); confirm.await()
            val session = assertNotNull(c.workspace.session())
            c.graph = engine(); c.setMode(mode)
            var seen: LocalInput? = null; var seenSeed: String? = null; var seenMode: String? = null
            c.engine = InferenceEngine { input, m, seed -> seen = input; seenMode = m; seenSeed = seed; "A town that files its silences as evidence." }
            assertEquals(true, c.generateSelected(session), mode)
            assertEquals(mode, seenMode)
            assertNotNull(seen!!.gap); assertTrue(seen!!.gap!!.instruction!!.isNotEmpty())
            assertEquals(mode == "lfm", seenSeed!!.isEmpty(), "only plain graph mode has no grammar seed")
            assertEquals("A town that files its silences as evidence.", c.state.value.premise)
            val saved = Json.parseToJsonElement(store.map.getValue(GraphEngine.KEY)).jsonArray
            assertEquals(1, saved.size)
            assertEquals(seen!!.gap!!.anchor, saved[0].jsonObject.getValue("anchor").jsonPrimitive.content)
            // A failure records nothing and replaces nothing.
            c.engine = InferenceEngine { _, _, _ -> error("The model did not return a usable original premise.") }
            assertEquals(false, c.generateSelected(session))
            assertEquals(1, Json.parseToJsonElement(store.map.getValue(GraphEngine.KEY)).jsonArray.size)
            assertEquals("A town that files its silences as evidence.", c.state.value.premise)
            // A restart reloads the history, so the next gap avoids the one just used.
            val again = PromptController(backgroundScope, fake, { "x" }, store) { 0.5 }
            again.graph = engine()
            assertEquals(listOf(seen!!.gap!!.anchor), again.associationSnapshot().map { it.anchor })
        }
    }

    @Test fun aSessionChangeWhileTheModelRunsDiscardsItsResultAndHistory() = runTest {
        val store = MapStore(); val fake = Fake()
        val c = PromptController(backgroundScope, fake, { "r1" }, store) { 0.5 }
        c.workspace.open("flux"); c.workspace.onEvent(WorkspaceEvent.Ready("flux", true))
        val confirm = async { c.workspace.confirm() }; runCurrent()
        c.workspace.onEvent(WorkspaceEvent.Result(fake.checks.last(), true, "ready", "ok")); confirm.await()
        val session = assertNotNull(c.workspace.session())
        c.graph = engine(); c.setMode("lfm"); c.setPremise("before")
        c.engine = InferenceEngine { _, _, _ -> c.workspace.closeBrowser(); "late" }
        assertEquals(false, c.generateSelected(session))
        assertEquals("before", c.state.value.premise)
        assertEquals(null, store.map[GraphEngine.KEY])
    }
}

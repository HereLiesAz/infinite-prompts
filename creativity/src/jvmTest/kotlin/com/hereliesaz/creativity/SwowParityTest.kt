package com.hereliesaz.creativity

import java.io.File
import kotlin.math.abs
import kotlin.test.*

/** The Kotlin search must reproduce the skill's swowlib.mjs on the bundled SWOW edges
 * (tests/fixtures/swow-golden.tsv: hops, cost and chain recorded from the skill).
 */
class SwowParityTest {
    private val graph = AssociationGraph.parse(File("data/swow/edges.tsv").readText())
    private val words = File("data/swow-words.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split('\t') }.associate { it[0] to it[1] }

    @Test fun bundledGraphHasTheDocumentedSize() {
        assertEquals(24_907, graph.size)
    }

    @Test fun pathsMatchTheSkill() {
        val golden = File("tests/fixtures/swow-golden.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        assertTrue(golden.size >= 40)
        for (g in golden) {
            val path = graph.path(words.getValue(g[0]), words.getValue(g[1]))
            if (g[2].isEmpty()) { assertNull(path, g.toString()); continue }
            assertNotNull(path, g.toString())
            assertEquals(g[2].toInt(), path.hops, g.toString())
            assertTrue(abs(g[3].toDouble() - path.cost) < 1e-9, g.toString())
            assertEquals(g[4], path.chain.joinToString(" > "), g.toString())
        }
    }

    @Test fun everyAppConceptHasACueWordInTheGraph() {
        val rows = File("data/app-concepts.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.filter { it[1] != "MECHANISM_BRIDGE" }
        for (r in rows) { val w = words[r[0]]; assertNotNull(w, r[0]); assertTrue(w in graph, "${r[0]} -> $w") }
    }
}

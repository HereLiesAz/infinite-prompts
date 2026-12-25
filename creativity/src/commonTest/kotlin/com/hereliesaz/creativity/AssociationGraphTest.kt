package com.hereliesaz.creativity

import kotlin.math.abs
import kotlin.math.ln
import kotlin.test.*

class AssociationGraphTest {
    // a-b 0.5, b-c 0.5, a-c 0.1, c-d 0.2 (stored c->d only: associations count both ways)
    private val edges = "cue\tresponse\tstrength_r123\tstrength_r1\na\tb\t0.5\t0.4\nb\tc\t0.5\t0.4\na\tc\t0.1\t0.1\nc\td\t0.2\t0.1\nz\tz2\t0.9\t0.9\n"
    private val graph = AssociationGraph.parse(edges)

    @Test fun cheapestChainBeatsTheDirectWeakEdge() {
        val path = graph.path("a", "c")!!
        assertEquals(listOf("a", "b", "c"), path.chain)
        assertEquals(2, path.hops)
        assertTrue(abs(path.cost - (-ln(0.5) * 2)) < 1e-12)
    }

    @Test fun associationsCountBothWaysAndUnreachableIsNull() {
        assertEquals(listOf("d", "c", "b", "a"), graph.path("D", "a")!!.chain)
        assertNull(graph.path("a", "z"))
        assertNull(graph.path("a", "missing"))
        assertFalse("missing" in graph)
        assertTrue("D" in graph)
    }

    @Test fun costsFromMatchesPathCosts() {
        val costs = graph.costsFrom("a")
        assertTrue(abs(costs.getValue("d") - graph.path("a", "d")!!.cost) < 1e-12)
        assertFalse("z" in costs)
    }

    @Test fun nearListsStrongestFirstAndCosineUsesResponseVectors() {
        assertEquals(listOf("b", "c"), graph.near("a", 5).map { it.first })
        assertEquals(0.5, graph.direct("a", "b"))
        assertEquals(0.0, graph.direct("b", "a"))
        assertNull(graph.responseCosine("a", "d"))
        assertTrue(graph.responseCosine("a", "a")!! > 0.999)
    }

    @Test fun costsOnlyForPairsWithKnownWordsAndPaths() {
        val rows = listOf("t\tPROBLEM_TENSION\tg\t", "v1\tDOMAIN_VEHICLE\tx\t", "v2\tDOMAIN_VEHICLE\tx\t", "v3\tDOMAIN_VEHICLE\tx\t")
        val words = "t\ta\nv1\tc\nv2\tz\n"
        val out = associationCosts(graph, words, rows)
        assertEquals(1, out.size)
        assertTrue(out[0].startsWith("t\tv1\t"))
        // t=a, v1=c: the cheapest chain is a-b-c at -ln(0.5) per hop.
        assertEquals(-ln(0.5) * 2, out[0].split('\t')[2].toDouble(), 1e-6)
    }

    @Test fun strongestFirstOrderingDiffersFromAlphabeticalOrder() {
        val g = AssociationGraph.parse("a\tb\t0.2\na\tz\t0.9\n")
        assertEquals(listOf("z", "b"), g.near("a", 5).map { it.first })
    }

    @Test fun responseCosineOfDistinctCuesUsesSharedResponses() {
        // x -> (r1 0.6, r2 0.8), y -> (r1 0.6, r3 0.8): dot 0.36, norms 1.0 each.
        val g = AssociationGraph.parse("x\tr1\t0.6\nx\tr2\t0.8\ny\tr1\t0.6\ny\tr3\t0.8\n")
        assertEquals(0.36, g.responseCosine("x", "y")!!, 1e-9)
    }

    @Test fun strengthsAboveOneAreIgnoredSoNoNegativeCycleCanHangSearch() {
        val g = AssociationGraph.parse("a\tb\t1.5\nb\tc\t0.5\n")
        assertFalse("a" in g)
        assertEquals(1, g.path("b", "c")!!.hops)
    }

    @Test fun malformedInputIsRejected() {
        assertFailsWith<IllegalArgumentException> { AssociationGraph.parse("cue\tresponse\tstrength\n") }
    }

    @Test fun capitalisedWordsWithNoLowercaseTwinCanBeQueried() {
        val graph = AssociationGraph.parse("Africa\tsafari\t0.5\nUS\tcountry\t0.4\nus\twe\t0.3")
        assertTrue("africa" in graph && "Africa" in graph)
        assertEquals("safari", graph.near("africa").single().first)
        assertEquals(0.5, graph.direct("africa", "safari"))
        assertEquals(1, graph.path("safari", "AFRICA")?.hops)
        // A lowercase entry still wins over a capitalised one.
        assertEquals("we", graph.near("US").single().first)
    }

    @Test fun conceptWithoutACueWordIsLookedUpByItsId() {
        val graph = AssociationGraph.parse("trust\tbridge\t0.5")
        val rows = listOf("trust\tPROBLEM_TENSION\tgeneral\tm", "bridge\tDOMAIN_VEHICLE\tengineering\tm")
        assertEquals(1, associationCosts(graph, "", rows).size)
    }
}

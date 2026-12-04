@file:OptIn(kotlin.js.ExperimentalJsExport::class)

import com.hereliesaz.creativity.*

/** Narrow JS boundary: rows contain id, role, domain, and pipe-separated mechanism IDs.
 * Observations contain two tab-separated concept IDs per successful use.
 * Results contain anchor, remote concept, novelty, observed count and shared mechanisms.
 */
@JsExport
fun rankAssociations(rows: Array<String>, observations: Array<String>): Array<String> {
    val graph = BisociativeGraph()
    val parsed = rows.map { it.split('\t').also { fields -> require(fields.size == 4) } }
    for (fields in parsed) graph.addNode(ConceptNode(fields[0], NodeRole.valueOf(fields[1]), fields[2].ifEmpty { null }))
    for (fields in parsed) for (bridge in fields[3].split('|').filter { it.isNotEmpty() }) graph.linkMechanism(fields[0], bridge)
    val ids = graph.concepts().map { it.id }.toSet()
    for (observation in observations) {
        val pair = observation.split('\t')
        if (pair.size == 2 && pair[0] in ids && pair[1] in ids) graph.addEdge(pair[0], pair[1])
    }
    return graph.concepts().filter { it.role == NodeRole.PROBLEM_TENSION }.flatMap { anchor ->
        graph.findStructuralGaps(anchor.id, NodeRole.DOMAIN_VEHICLE, rows.size, Double.POSITIVE_INFINITY)
    }.sortedWith(compareByDescending<StructuralGap> { it.noveltyScore }.thenBy { it.nodeA.id }.thenBy { it.nodeB.id })
        .map { listOf(it.nodeA.id, it.nodeB.id, it.noveltyScore.toString(), it.observedCooccurrence.toString(), it.sharedBridges.joinToString("|")).joinToString("\t") }.toTypedArray()
}

/** Export the shared image-premise synthesis instruction without a second implementation. */
@JsExport
fun imageSynthesisInstruction(): String = synthesisInstruction(SynthesisMode.IMAGE_PREMISE)

/** Executable linking root; exported functions are called by the PWA, not main. */
fun main() = Unit

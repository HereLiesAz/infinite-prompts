@file:OptIn(kotlin.js.ExperimentalJsExport::class)

import com.hereliesaz.creativity.*

/** Narrow JS boundary: rows contain id, role, domain, and pipe-separated mechanism IDs.
 * Observations contain two tab-separated concept IDs per successful use.
 * Embedding rows contain id and comma-separated genuine vectors from a single encoder.
 * Results contain anchor, remote concept, novelty, observed count, shared mechanisms and optional cosine distance.
 */
@JsExport
fun rankAssociations(rows: Array<String>, observations: Array<String>, embeddings: Array<String> = emptyArray()): Array<String> {
    val graph = BisociativeGraph()
    val parsed = rows.map { it.split('\t').also { fields -> require(fields.size == 4) } }
    val vectors = mutableMapOf<String, List<Double>>()
    val known = parsed.map { it[0] }.toSet()
    var dimension: Int? = null
    for (row in embeddings) {
        val fields = row.split('\t'); require(fields.size == 2 && fields[0] in known && fields[0] !in vectors)
        val values = fields[1].split(',').map { it.toDouble() }
        require(values.isNotEmpty() && values.all { it.isFinite() } && values.any { it != 0.0 })
        if (dimension == null) dimension = values.size
        require(values.size == dimension)
        vectors[fields[0]] = values
    }
    for (fields in parsed) graph.addNode(ConceptNode(fields[0], NodeRole.valueOf(fields[1]), fields[2].ifEmpty { null }, vectors[fields[0]]))
    for (fields in parsed) for (bridge in fields[3].split('|').filter { it.isNotEmpty() }) graph.linkMechanism(fields[0], bridge)
    val ids = graph.concepts().map { it.id }.toSet()
    for (observation in observations) {
        val pair = observation.split('\t')
        if (pair.size == 2 && pair[0] in ids && pair[1] in ids) graph.addEdge(pair[0], pair[1])
    }
    return graph.concepts().filter { it.role == NodeRole.PROBLEM_TENSION }.flatMap { anchor ->
        graph.findStructuralGaps(anchor.id, NodeRole.DOMAIN_VEHICLE, rows.size, Double.POSITIVE_INFINITY)
    }.sortedWith(compareByDescending<StructuralGap> { it.noveltyScore }.thenBy { it.nodeA.id }.thenBy { it.nodeB.id })
        .map { listOf(it.nodeA.id, it.nodeB.id, it.noveltyScore.toString(), it.observedCooccurrence.toString(), it.sharedBridges.joinToString("|"), it.semanticDistance?.toString().orEmpty()).joinToString("\t") }.toTypedArray()
}

/** Export the shared image-premise synthesis instruction without a second implementation. */
@JsExport
fun imageSynthesisInstruction(): String = synthesisInstruction(SynthesisMode.IMAGE_PREMISE)

/** Mode names are SynthesisMode constants (e.g. PROBLEM_SOLVING); unknown names throw. */
@JsExport
fun synthesisInstructionFor(mode: String, rhetoricalDevice: String = "chiasmus"): String =
    synthesisInstruction(SynthesisMode.valueOf(mode), rhetoricalDevice)

/** Same prompt as the Kotlin synthesisPrompt for a ranked pair; bridges are pipe-separated mechanism IDs. */
@JsExport
fun synthesisPromptFor(anchor: String, remote: String, bridges: String, mode: String, rhetoricalDevice: String = "chiasmus"): String =
    synthesisPrompt(
        StructuralGap(ConceptNode(anchor), ConceptNode(remote), 0.0, 0.0, bridges.split('|').filter { it.isNotEmpty() }, null, true),
        SynthesisMode.valueOf(mode), rhetoricalDevice)

/** Reference blocks (mechanism meanings; lexical material outside IMAGE_PREMISE) for pipe-separated bridges.
 * Arguments are raw TSV texts; pass an empty string for any that is not needed.
 */
@JsExport
fun synthesisContextFor(mode: String, bridges: String, definitions: String = "", lexicon: String = "", norms: String = ""): String =
    PromptContext(definitions, lexicon, norms).blocks(bridges.split('|').filter { it.isNotEmpty() }, SynthesisMode.valueOf(mode))

/** synthesisPromptFor followed by the context blocks, exactly as the Kotlin synthesisPrompt builds it. */
@JsExport
fun synthesisPromptWithContext(anchor: String, remote: String, bridges: String, mode: String, rhetoricalDevice: String = "chiasmus", definitions: String = "", lexicon: String = "", norms: String = ""): String =
    synthesisPrompt(
        StructuralGap(ConceptNode(anchor), ConceptNode(remote), 0.0, 0.0, bridges.split('|').filter { it.isNotEmpty() }, null, true),
        SynthesisMode.valueOf(mode), rhetoricalDevice, PromptContext(definitions, lexicon, norms))

/** Parse and validate concept row text; throws with the offending line named. */
@JsExport
fun parseConceptRows(text: String): Array<String> = ConceptRows.parse(text).toTypedArray()

/** Executable linking root; exported functions are called by the PWA, not main. */
fun main() = Unit

package com.hereliesaz.creativity

/** Words for one mechanism: WordNet terms and VerbNet verbs. */
data class LexiconEntry(val terms: List<String>, val verbs: List<String>)

/** Reference text a synthesis prompt can carry beyond the bare mechanism names.
 * Inputs are the raw TSV texts (definitions: `id<TAB>text`; lexicon: the otherwise lexicon.tsv;
 * norms: `word<TAB>zipf`). They are parsed lazily, so a mode that does not need norms never reads them.
 */
class PromptContext(private val definitions: String = "", private val lexicon: String = "", private val norms: String = "") {
    private val meanings: Map<String, String> by lazy {
        tsvLines(definitions).mapNotNull { f -> if (f.size >= 2) f[0] to f[1] else null }.toMap()
    }
    private val words: Map<String, LexiconEntry> by lazy {
        tsvLines(lexicon).filter { it.size >= 5 }.associate { f ->
            f[0] to LexiconEntry(f[2].split('|').filter { it.isNotEmpty() }, f[4].split('|').filter { it.isNotEmpty() })
        }
    }
    private val frequency: Map<String, Double> by lazy {
        tsvLines(norms).mapNotNull { f -> f.getOrNull(1)?.toDoubleOrNull()?.let { f[0].lowercase() to it } }.toMap()
    }

    /** Most familiar words first (norms), words without a norm last in their original order. */
    private fun familiar(list: List<String>): List<String> =
        if (frequency.isEmpty()) list else list.sortedByDescending { frequency[it.lowercase()] ?: Double.NEGATIVE_INFINITY }

    /** The reference blocks for [bridges], or an empty string when there is nothing to add.
     * IMAGE_PREMISE gets mechanism meanings only: its instruction forbids requiring either domain's
     * vocabulary, so no word lists are offered. At most [maxBridges] mechanisms are described.
     */
    fun blocks(bridges: List<String>, mode: SynthesisMode, maxBridges: Int = 4): String {
        val chosen = bridges.filter { it.isNotEmpty() }.take(maxBridges)
        val out = mutableListOf<String>()
        val described = chosen.mapNotNull { b -> meanings[b]?.let { "- $b: $it" } }
        if (described.isNotEmpty()) out.add("Mechanism meanings:\n" + described.joinToString("\n"))
        if (mode != SynthesisMode.IMAGE_PREMISE) {
            val lines = chosen.mapNotNull { b ->
                val entry = words[b] ?: return@mapNotNull null
                val terms = familiar(entry.terms).take(10).joinToString(", ")
                val verbs = familiar(entry.verbs).take(10).joinToString(", ")
                "- $b: $terms" + if (verbs.isNotEmpty()) "; verbs: $verbs" else ""
            }
            if (lines.isNotEmpty()) out.add("Lexical material (WordNet, VerbNet; optional vocabulary for the mechanisms, use only what helps):\n" + lines.joinToString("\n"))
        }
        return out.joinToString("\n")
    }

    private companion object {
        fun tsvLines(text: String): List<List<String>> =
            text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
    }
}

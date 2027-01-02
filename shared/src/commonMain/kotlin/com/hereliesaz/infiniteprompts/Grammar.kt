package com.hereliesaz.infiniteprompts

/** A generated premise: [core] is the editable text, [prompt] is the core plus the fixed style suffix. */
data class Candidate(val core: String, val family: String, val prompt: String)

/**
 * A non-LLM grammar ported from app/grammar.mjs. Each production encodes a distinct conceptual
 * relationship; it generates premises, not visual specifications. Recursive rules are bounded.
 */
object Grammar {
    const val SUFFIX = "Monochromatic, minimalistic dark dramatic lighting, nearly silhouetted with an emotionally charged composition."
    val families: List<String> get() = GrammarData.families
    internal val SYMBOL = Regex("<([a-zA-Z]+)>")
    private val SPACES = Regex("\\s+")

    private fun choose(values: List<String>, rng: Rng) = values[(rng() * values.size).toInt()]

    private fun expand(recipe: Recipe, key: String, rng: Rng, depth: Int = 0): String {
        check(depth <= 8) { "Grammar depth exceeded" }
        val values = recipe.rules[key] ?: recipe.lex[key] ?: error("Unknown grammar symbol $key")
        return SYMBOL.replace(choose(values, rng)) { expand(recipe, it.groupValues[1], rng, depth + 1) }
    }

    /** Generate a premise. The suffix is appended unchanged. [family] is `any` or one of [families]. */
    fun generate(family: String = "any", rng: Rng, avoid: Collection<String> = emptyList(), ratings: List<Rating> = emptyList(), recipe: Recipe = Recipe()): Candidate {
        require(family == "any" || family in families) { "Unknown family" }
        val seen = HashSet(avoid)
        val candidates = ArrayList<Candidate>()
        val poolSize = if (ratings.isNotEmpty()) 6 else 1
        var i = 0
        while (i < 100 && candidates.size < poolSize) {
            i++
            val selected = if (family == "any") choose(families, rng) else family
            var core = expand(recipe, selected, rng).replace(SPACES, " ").trim()
            core = core.substring(0, 1).uppercase() + core.substring(1) + "."
            if (!seen.add(core) || recipe.bans(core)) continue
            candidates.add(Candidate(core, selected, "$core $SUFFIX"))
        }
        check(candidates.isNotEmpty()) { "Could not find a fresh premise" + if (recipe.banned.isEmpty()) "" else "; your banned phrases may be too broad" }
        return Feedback.prefer(candidates, ratings, rng)
    }
}

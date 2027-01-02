package com.hereliesaz.infiniteprompts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Everything about how a premise is built, as data the user (or a model acting on their direction) may change. The
 * engine is fixed; this is what it reads. The default is exactly the built-in behaviour. It is never code: a recipe
 * cannot run anything, and it never reaches the provider page.
 *
 * [rules] and [lex] feed the grammar (the family names stay fixed). [instruction] and [examples] are what a model mode
 * is told. [banned] phrases are refused from every mode.
 */
data class Recipe(
    val instruction: String = LocalPrompt.SYSTEM,
    val examples: List<String> = LocalPrompt.EXAMPLES,
    val banned: List<String> = emptyList(),
    val rules: Map<String, List<String>> = GrammarData.rules,
    val lex: Map<String, List<String>> = GrammarData.lex,
) {
    /** Whether [text] contains a banned phrase, ignoring case, on word boundaries. */
    fun bans(text: String): Boolean = banned.any { phrase ->
        var at = text.indexOf(phrase, ignoreCase = true)
        while (at >= 0) {
            val end = at + phrase.length
            if ((at == 0 || !text[at - 1].isLetterOrDigit()) && (end == text.length || !text[end].isLetterOrDigit())) return@any true
            at = text.indexOf(phrase, at + 1, ignoreCase = true)
        }
        false
    }

    fun toJson(): String = pretty.encodeToString(JsonElement.serializer(), JsonObject(mapOf(
        "instruction" to JsonPrimitive(instruction), "examples" to list(examples), "banned" to list(banned),
        "rules" to JsonObject(rules.mapValues { list(it.value) }), "lex" to JsonObject(lex.mapValues { list(it.value) }),
    )))

    /** Only what differs from the default, so later changes to the built-in data still arrive. */
    fun toStored(): String {
        val base = Recipe()
        fun table(own: Map<String, List<String>>, standard: Map<String, List<String>>) =
            JsonObject(own.filter { standard[it.key] != it.value }.mapValues { list(it.value) })
        return JsonObject(buildMap {
            if (instruction != base.instruction) put("instruction", JsonPrimitive(instruction))
            if (examples != base.examples) put("examples", list(examples))
            if (banned != base.banned) put("banned", list(banned))
            if (rules != base.rules) put("rules", table(rules, base.rules))
            if (lex != base.lex) put("lex", table(lex, base.lex))
        }).toString()
    }

    /**
     * This recipe with the fields of [patch] replaced. Lists replace whole; `rules` and `lex` replace only the keys
     * named. Throws with a readable reason when the result could not generate.
     */
    fun patched(patch: JsonObject): Recipe {
        val unknown = patch.keys - KEYS
        require(unknown.isEmpty()) { "Unknown recipe field: ${unknown.first()}" }
        fun strings(value: JsonElement, name: String): List<String> {
            val array = value as? JsonArray ?: throw IllegalArgumentException("$name must be a list.")
            return array.map { item ->
                val text = (item as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
                require(text.isNotEmpty() && text.length <= MAX_ENTRY) { "$name holds an empty or oversized entry." }
                text
            }.also { require(it.size <= MAX_LIST) { "$name is too long." } }
        }
        fun table(name: String, current: Map<String, List<String>>): Map<String, List<String>> {
            val value = patch[name] ?: return current
            val table = value as? JsonObject ?: throw IllegalArgumentException("$name must be an object.")
            return current + table.mapValues { (key, entries) ->
                strings(entries, "$name.$key").also { require(it.isNotEmpty()) { "$name.$key is empty." } }
            }
        }
        val text = patch["instruction"]?.let { value ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                ?.takeIf { it.isNotEmpty() && it.length <= MAX_INSTRUCTION }
                ?: throw IllegalArgumentException("instruction must be a non-empty, reasonably short string.")
        } ?: instruction
        return Recipe(text, patch["examples"]?.let { strings(it, "examples") } ?: examples,
            patch["banned"]?.let { strings(it, "banned") } ?: banned, table("rules", rules), table("lex", lex)).also { it.check() }
    }

    /**
     * Every family can be expanded: symbols resolve, nothing recurses past the grammar's depth, and no premise can grow
     * past [MAX_ENTRY]. Each symbol is measured once, so a recipe cannot make checking itself expensive.
     */
    private fun check() {
        require((rules.values + lex.values).sumOf { it.size } <= MAX_ENTRIES) { "The grammar is too large." }
        val sizes = HashMap<String, Pair<Int, Int>>() // longest expansion, depth below
        val open = HashSet<String>()
        fun measure(key: String): Pair<Int, Int> {
            sizes[key]?.let { return it }
            require(open.add(key) && open.size <= 9) { "<$key> nests too deeply." }
            val values = rules[key] ?: lex[key] ?: throw IllegalArgumentException("<$key> is used but not defined.")
            var longest = 0
            var depth = 0
            for (value in values) {
                var length = Grammar.SYMBOL.replace(value, "").length
                for (symbol in Grammar.SYMBOL.findAll(value)) {
                    val below = measure(symbol.groupValues[1])
                    length += below.first
                    depth = maxOf(depth, below.second + 1)
                    require(length <= MAX_ENTRY && depth <= 8) { "<$key> expands too far." }
                }
                longest = maxOf(longest, length)
            }
            open.remove(key)
            return (longest to depth).also { sizes[key] = it }
        }
        GrammarData.families.forEach { measure(it) }
    }

    /** The fields that differ from [other], in words, for the user to approve. */
    fun changes(other: Recipe): String = buildList {
        fun diff(name: String, old: List<String>, new: List<String>) {
            if (old == new) return
            val lines = (old - new.toSet()).joinToString("") { "\n  - $it" } + (new - old.toSet()).joinToString("") { "\n  + $it" }
            add("$name:" + lines.ifEmpty { " reordered or repeats changed\n  " + new.joinToString("\n  ") })
        }
        if (other.instruction != instruction) add("instruction:\n  ${other.instruction}")
        diff("examples", examples, other.examples)
        diff("banned", banned, other.banned)
        (rules.keys + other.rules.keys).forEach { diff("rules.$it", rules[it].orEmpty(), other.rules[it].orEmpty()) }
        (lex.keys + other.lex.keys).forEach { diff("lex.$it", lex[it].orEmpty(), other.lex[it].orEmpty()) }
    }.joinToString("\n")

    companion object {
        const val KEY = "otherwise.recipe"
        private const val MAX_ENTRY = 400
        private const val MAX_LIST = 300
        private const val MAX_INSTRUCTION = 4000
        private const val MAX_ENTRIES = 3000
        private val KEYS = setOf("instruction", "examples", "banned", "rules", "lex")
        private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }
        private fun list(values: List<String>) = JsonArray(values.map(::JsonPrimitive))

        /** A recipe from hand-edited or stored JSON, over the defaults. */
        fun parse(json: String): Recipe {
            val value = try { Json.parseToJsonElement(json) } catch (_: Exception) { null }
            return Recipe().patched(value as? JsonObject ?: throw IllegalArgumentException("The recipe is not a JSON object."))
        }
    }
}

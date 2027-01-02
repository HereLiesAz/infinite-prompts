package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One HTTPS POST of a JSON body, answered with the status code and the response body. */
fun interface ChatTransport {
    suspend fun post(url: String, body: String): Pair<Int, String>
}

/** A free OpenAI-compatible endpoint that answers with no key. */
data class KeylessModel(val name: String, val baseUrl: String, val model: String)

/**
 * The API point for changing how prompts are built: plain-language direction in, a changed [Recipe] out, by whichever
 * free keyless model answers first. Only the recipe and the direction are sent: no ratings, history or page content.
 * These gateways may log what they are sent. Nothing is applied here; the user approves the result.
 */
class RecipeRewriter(private val transport: ChatTransport, private val models: List<KeylessModel> = MODELS) {
    data class Proposal(val recipe: Recipe, val model: String)

    /** [grammarOnly] is set in Pattern mode, which reads rules, lex and banned and nothing else. */
    suspend fun rewrite(current: Recipe, direction: String, grammarOnly: Boolean = false): Proposal {
        require(direction.isNotBlank()) { "Say what should change first." }
        val failures = ArrayList<String>()
        for (model in models) {
            try {
                val (code, body) = transport.post("${model.baseUrl}/chat/completions", request(model, current, direction.take(MAX_DIRECTION), grammarOnly))
                if (code !in 200..299) { failures.add("${model.name}: HTTP $code"); continue }
                val next = current.patched(patch(body))
                val idle = next == current || grammarOnly && next.rules == current.rules && next.lex == current.lex && next.banned == current.banned
                if (idle) { failures.add("${model.name}: changed nothing this mode reads"); continue }
                return Proposal(next, model.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures.add("${model.name}: ${e.message}")
            }
        }
        error("No free model could do that. " + failures.joinToString("; "))
    }

    private fun request(model: KeylessModel, current: Recipe, direction: String, grammarOnly: Boolean): String = JsonObject(mapOf(
        "model" to JsonPrimitive(model.model),
        "stream" to JsonPrimitive(false),
        "messages" to JsonArray(listOf("system" to if (grammarOnly) "$SYSTEM $GRAMMAR_ONLY" else SYSTEM, "user" to "Direction:\n$direction\n\nRecipe:\n${current.toJson()}").map { (role, content) ->
            JsonObject(mapOf("role" to JsonPrimitive(role), "content" to JsonPrimitive(content)))
        }),
    )).toString()

    /** The JSON object in the reply, whether or not the model wrapped it in prose or a fence. */
    private fun patch(body: String): JsonObject {
        val choice = ((Json.parseToJsonElement(body) as? JsonObject)?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject
        val content = ((choice?.get("message") as? JsonObject)?.get("content") as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: error("empty reply")
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        check(start >= 0 && end > start) { "reply held no JSON" }
        return Json.parseToJsonElement(content.substring(start, end + 1)) as? JsonObject ?: error("reply held no JSON object")
    }

    companion object {
        private const val MAX_DIRECTION = 2000

        /** The keyless gateways The Aive and IDEaz use, best limits first (Kilo 200/h; LLM7 tight; OVHcloud 2/min). */
        val MODELS = listOf(
            KeylessModel("Kilo", "https://api.kilo.ai/api/gateway", "kilo-auto/free"),
            KeylessModel("LLM7", "https://api.llm7.io/v1", "default"),
            KeylessModel("OVHcloud", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", "gpt-oss-120b"),
            KeylessModel("BlockRun", "https://blockrun.ai/api/v1", "nvidia/nemotron-3-super-120b"),
        )

        private val SYSTEM = "You edit a recipe that builds image-generation premises. Apply the user's direction. " +
            "Fields: instruction (what a language model is told to write), examples (sample premises), banned (words or " +
            "phrases no premise may contain), rules (grammar sentence patterns; <name> refers to a rules or lex key), " +
            "lex (word lists). Reply with only a JSON object holding the fields you change. In rules and lex include only " +
            "changed keys, each with its complete new list. Lists you include replace the old list entirely. " +
            "Model premises that mention shapes, appearance, depiction, personification, visual metaphors, silhouettes, " +
            "monochrome, lighting or composition are always rejected; never ask for them."
        private const val GRAMMAR_ONLY = "Only rules, lex and banned are in use right now: express the direction through those."
    }
}

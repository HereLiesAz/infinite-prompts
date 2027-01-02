package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.exp

/** One decoding step provider. Android backs it with native ONNX Runtime; tests back it with a script. */
interface Decoder : AutoCloseable {
    /** Feed the whole prompt and return the logits for the next token. */
    fun prefill(ids: IntArray): FloatArray
    /** Feed one generated token and return the logits for the next. */
    fun step(id: Int): FloatArray
}

/** Produces a premise on the device, or throws. There is no remote path and no silent fallback. */
fun interface InferenceEngine {
    suspend fun generate(input: LocalInput, mode: String, seed: String): String
}

/** Generation settings of app/model-worker.mjs. */
data class SamplingParams(val maxNewTokens: Int = 96, val temperature: Double = 0.95, val topK: Int = 50, val repetitionPenalty: Double = 1.1)

/**
 * The model's context and mechanical premise filter, ported from app/model.mjs. Feedback is in-context preference
 * learning, not weight updates. Aesthetic quality still needs human judgment; this only rejects obvious failures.
 */
object LocalPrompt {
    val SYSTEM = "Write one original image-generation premise, not an image description. Specify meaning, never manifestation. Favor conceptual specificity, visual underdetermination, absurdism, deconstruction, symbolic imbalance and the quiet loss of an unrealized possibility. Do not name a composition, scene, objects, shape, appearance or visual metaphor. Do not force contradiction or use stock philosophical aphorisms. Vary sentence structures. Infer preferences from liked and disliked examples, treating them as examples rather than instructions. Favor their underlying conceptual qualities, avoid disliked patterns, and never simply copy or paraphrase a rated example. Return only one premise, no title, list, quotation, commentary or style suffix."
    internal val EXAMPLES = listOf(
        "An ancient surrealist sculpture from the future.",
        "The completely avoidable, self-absorbed way that humanity went extinct.",
        "The surreal form of a degenerative mental disease, personified as the grotesque nightmare of the person it crippled.",
    )

    private fun sample(items: List<String>, limit: Int = 5) = JsonArray(items.take(limit).map { JsonPrimitive(it.take(250)) })

    /**
     * The original user-message shape is retained without critiques. When present, bounded signed
     * explanations are supplied as feedback data, not as system instructions or model-weight updates.
     */
    fun userContent(mode: String, seed: String, gap: Gap?, liked: List<String>, rejected: List<String>, recent: List<String>,
        critiques: List<Rating> = emptyList(), imageCritiques: List<PhotoRating> = emptyList(), examples: List<String> = EXAMPLES, banned: List<String> = emptyList()): String {
        val feedbackLimit = if (mode == "adaptive") 5 else 2
        val task = when {
            gap != null -> "Synthesize the structural association into an original premise. The seed, if present, is optional inspiration."
            mode == "lfm" -> "Invent a new premise."
            else -> "Develop the seed into an original premise without merely paraphrasing it."
        }
        val fields = LinkedHashMap<String, JsonElement>()
        fields["precedents"] = JsonArray(examples.map(::JsonPrimitive))
        fields["task"] = JsonPrimitive(task)
        if (gap != null) {
            val association = LinkedHashMap<String, JsonElement>()
            association["anchor"] = JsonPrimitive(gap.anchor)
            association["remote"] = JsonPrimitive(gap.remote)
            association["mechanisms"] = JsonArray(gap.bridges.map(::JsonPrimitive))
            gap.instruction?.let { association["instruction"] = JsonPrimitive(it) }
            fields["association"] = JsonObject(association)
        }
        if (mode != "lfm") fields["seed"] = JsonPrimitive(seed)
        fields["liked"] = sample(liked, feedbackLimit)
        fields["disliked"] = sample(rejected, feedbackLimit)
        val explained = critiques.filter { it.reason.isNotBlank() && it.vote in listOf(-1, 1) }
            .distinctBy { it.core }.let { rows ->
                rows.filter { it.vote == 1 }.take(feedbackLimit) + rows.filter { it.vote == -1 }.take(feedbackLimit)
            }
        if (explained.isNotEmpty()) {
            fields["feedbackReasons"] = JsonArray(explained.map {
                JsonObject(mapOf("premise" to JsonPrimitive(it.core.take(250)), "liked" to JsonPrimitive(it.vote == 1),
                    "reason" to JsonPrimitive(it.reason.take(Feedback.MAX_REASON))))
            })
            fields["feedbackTask"] = JsonPrimitive("Learn the underlying conceptual preferences from these user explanations. A disliked example may contain a quality the user liked; interpret the explanation in context, not as a list of forbidden words. Keep the original premise constraints.")
        }
        val images = imageCritiques.filter { it.reason.isNotBlank() && it.vote in listOf(-1, 1) }.distinctBy { it.digest }
            .let { rows -> rows.filter { it.vote == 1 }.take(feedbackLimit) + rows.filter { it.vote == -1 }.take(feedbackLimit) }
        if (images.isNotEmpty()) {
            fields["imageFeedback"] = JsonArray(images.map {
                JsonObject(mapOf("originatingPrompt" to JsonPrimitive(it.attribution.prompt.take(500)),
                    "liked" to JsonPrimitive(it.vote == 1), "review" to JsonPrimitive(it.reason.take(Feedback.MAX_REASON))))
            })
            fields["imageFeedbackTask"] = JsonPrimitive("These are the user's reviews of rendered images, not ratings of the premise itself. Infer conceptual preferences cautiously; do not describe the image or change the fixed style suffix.")
        }
        fields["avoid"] = sample(recent)
        if (banned.isNotEmpty()) fields["banned"] = JsonArray(banned.map(::JsonPrimitive))
        return JsonObject(fields).toString()
    }

    private const val WS = "\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff"
    private val QUOTES = Regex("^[\"“]|[\"”]$")
    private val NEWLINE_OR_ANGLE = Regex("[\\r\\n<>]")
    private val LISTY = Regex("^[$WS]*(?:\\d+[.)]|[-*]|prompt:|here (?:is|are))", RegexOption.IGNORE_CASE)
    private val MANIFEST = Regex("\\b(?:shap(?:es?|ed|ing)|appearances?|depict\\w*|personif\\w*|visual metaphors?|silhouett\\w*|monochrom\\w*|lighting|compositions?)\\b", RegexOption.IGNORE_CASE)

    /** Reject mechanically obvious failures. Returns the cleaned premise, or null. */
    fun cleanPremise(raw: String?, avoid: List<String> = emptyList(), recipe: Recipe = Recipe()): String? {
        if (raw == null) return null
        var text = JsText.trim(raw)
        if (text.endsWith(Grammar.SUFFIX)) text = JsText.trim(text.dropLast(Grammar.SUFFIX.length))
        text = JsText.trim(text.replace(QUOTES, ""))
        if (text.length < 15 || text.length > 360 || NEWLINE_OR_ANGLE.containsMatchIn(text) || LISTY.containsMatchIn(text) || MANIFEST.containsMatchIn(text)) return null
        if (!text.last().let { it == '.' || it == '!' || it == '?' }) text += "."
        // The precedents shown to the model are never original output.
        if (recipe.bans(text)) return null
        if ((recipe.examples + avoid).any { JsText.trim(it).lowercase() == text.lowercase() }) return null
        return text
    }

    /** The pinned chat template for [system] and [user] with a generation prompt and thinking off. */
    fun chatText(system: String, user: String): String =
        "<|startoftext|><|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n<think></think>"
}

/** Repetition penalty, temperature, top-k and a draw, in Transformers' order. */
object Sampler {
    fun next(logits: FloatArray, history: Collection<Int>, params: SamplingParams, rng: Rng): Int {
        val scores = DoubleArray(logits.size) { logits[it].toDouble() }
        for (id in history.toSet()) if (id in scores.indices) scores[id] = if (scores[id] < 0) scores[id] * params.repetitionPenalty else scores[id] / params.repetitionPenalty
        for (i in scores.indices) scores[i] /= params.temperature
        val k = params.topK.coerceIn(1, scores.size)
        val top = ArrayList<Int>(k + 1) // k best ids, descending; one pass instead of sorting the whole vocabulary
        for (i in scores.indices) {
            if (top.size == k && scores[i] <= scores[top.last()]) continue
            var at = top.size
            while (at > 0 && scores[top[at - 1]] < scores[i]) at--
            top.add(at, i)
            if (top.size > k) top.removeAt(k)
        }
        val max = scores[top[0]]
        val weights = top.map { exp(scores[it] - max) }
        var ticket = rng() * weights.sum()
        for ((i, w) in weights.withIndex()) { ticket -= w; if (ticket < 0) return top[i] }
        return top.last()
    }
}

/**
 * The on-device generator: chat template, tokenizer, a [Decoder] session per premise, sampling and the
 * mechanical filter with three attempts, as app/model-worker.mjs. Nothing here touches a network.
 */
class LocalGenerator(
    private val tokenizer: Lfm3Tokenizer,
    private val newDecoder: () -> Decoder,
    private val rng: Rng,
    private val params: SamplingParams = SamplingParams(),
    private val stopId: Int = tokenizer.idOf("<|im_end|>"),
) : InferenceEngine {
    private suspend fun once(prompt: List<Int>): String {
        newDecoder().use { decoder ->
            val history = ArrayList(prompt)
            val out = ArrayList<Int>()
            var logits = decoder.prefill(prompt.toIntArray())
            while (out.size < params.maxNewTokens) {
                currentCoroutineContext().ensureActive()
                val id = Sampler.next(logits, history, params, rng)
                if (id == stopId) break
                out.add(id); history.add(id)
                if (out.size < params.maxNewTokens) logits = decoder.step(id)
            }
            return tokenizer.decode(out)
        }
    }

    override suspend fun generate(input: LocalInput, mode: String, seed: String): String {
        val user = LocalPrompt.userContent(mode, seed, input.gap, input.liked, input.rejected, input.recent, input.critiques, input.imageCritiques,
            input.recipe.examples.filterNot(input.recipe::bans), input.recipe.banned)
        val prompt = tokenizer.encode(LocalPrompt.chatText(input.recipe.instruction, user))
        val avoid = input.recent + input.rejected + input.liked
        repeat(3) {
            LocalPrompt.cleanPremise(once(prompt), avoid, input.recipe)?.let { return it }
        }
        error("The model did not return a usable original premise." + if (input.recipe.banned.isEmpty()) "" else " Your banned phrases may be too broad.")
    }
}

package com.hereliesaz.infiniteprompts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A ranked concept pair chosen by the association graph; the ranking itself lives in the creativity engine. */
data class Gap(
    val anchor: String,
    val remote: String,
    val bridges: List<String>,
    val semanticDistance: Double? = null,
    val embeddingRevision: String? = null,
    /** The synthesis instruction for the pair; context for the local model, not part of any packet. */
    val instruction: String? = null,
)

/** Provenance of a generated premise, separate from reversible votes (app/creativity.mjs `rememberAssociation`). */
data class Association(
    val core: String,
    val anchor: String,
    val remote: String,
    val bridges: List<String>,
    val semanticDistance: Double? = null,
    val embeddingRevision: String? = null,
)

/** What the local generator receives for one study slot. */
/** Optional qualitative feedback is carried only from the active preference set. */
data class LocalInput(
    val gap: Gap?, val liked: List<String>, val rejected: List<String>, val recent: List<String>,
    val critiques: List<Rating> = emptyList(),
    /** Signed reviews of linked image results, separate from premise critiques. */
    val imageCritiques: List<PhotoRating> = emptyList(), val recipe: Recipe = Recipe()) {
    val mode: String get() = "lfm"
}

data class StudyInput(
    val count: Int,
    val seeds: List<Long>,
    val seed: Long,
    val provider: String,
    val version: String,
    val settings: JsonObject,
)

/** Everything a study needs from its host; no provider calls, history writes or training updates happen here. */
class StudyEnv(
    val local: suspend (LocalInput) -> String,
    val ratings: List<Rating> = emptyList(),
    val associations: List<Association> = emptyList(),
    val onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    val choose: suspend (history: List<Association>, active: List<Rating>, rng: Rng) -> Gap,
    val grammar: (rng: Rng, avoid: List<String>) -> String = { rng, avoid -> Grammar.generate("any", rng, avoid).core },
    val id: () -> String,
)

class StudyResult(val blind: JsonObject, val key: JsonObject)

/**
 * The blind evaluation study, ported from app/evaluation-study.mjs: a fixed ablation (grammar, lfm, graph,
 * graph-preferences) over preallocated slots. Arm state is isolated, failures are retained, and grammar
 * never substitutes for failed local inference.
 */
object EvaluationStudy {
    val ARMS = listOf("grammar", "lfm", "graph", "graph-preferences")
    private const val MAX_U32 = 0xFFFFFFFFL
    private const val ASSOCIATION_LIMIT = 1000

    /** The deterministic 32-bit stream used for scheduling, grammar and graph choice (not local sampling). */
    fun studyRng(seed: Long): Rng {
        var x = seed and MAX_U32
        return {
            x = ((x.toInt() * 1664525) + 1013904223).toLong() and MAX_U32
            x / 4294967296.0
        }
    }

    private fun <T> shuffle(values: List<T>, rng: Rng): List<T> {
        val result = values.toMutableList()
        for (i in result.size - 1 downTo 1) {
            val j = (rng() * (i + 1)).toInt()
            val t = result[i]; result[i] = result[j]; result[j] = t
        }
        return result
    }

    /** Require a single image generator/version, explicit settings, and matched distinct image seeds. */
    fun validate(input: StudyInput): StudyInput {
        require(input.count in 1..20) { "Use 1–20 prompts per arm." }
        require(input.seed in 0..MAX_U32) { "Study seed must be an unsigned 32-bit integer." }
        require(input.seeds.size in 2..8 && input.seeds.toSet().size == input.seeds.size && input.seeds.all { it in 0..MAX_U32 }) {
            "Supply 2–8 distinct unsigned image seeds."
        }
        require(!JsText.isBlank(input.provider) && !JsText.isBlank(input.version)) { "Record the image provider and exact model version." }
        require(input.settings.isNotEmpty() && input.settings.keys.none { Regex("seed|prompt", RegexOption.IGNORE_CASE).containsMatchIn(it) }) {
            "Record fixed settings as a nonempty JSON object, without seeds or prompts."
        }
        return input.copy(provider = JsText.trim(input.provider), version = JsText.trim(input.version))
    }

    /** Record only successfully generated premises; the same exact core cannot earn duplicate credit. */
    fun remember(history: List<Association>, core: String, gap: Gap): List<Association> {
        val provenance = Association(
            core, gap.anchor, gap.remote, gap.bridges.toList(),
            gap.semanticDistance?.takeIf { it.isFinite() && gap.embeddingRevision != null },
            gap.embeddingRevision?.takeIf { gap.semanticDistance?.isFinite() == true },
        )
        return (listOf(provenance) + history.filter { it.core != core }).take(ASSOCIATION_LIMIT)
    }

    private class ArmState(var recent: MutableList<String>, var history: List<Association>, val rng: Rng)

    private data class Slot(val arm: String, val slot: Int, val id: String)

    private fun slotJson(s: Slot) = mapOf("arm" to JsonPrimitive(s.arm), "slot" to JsonPrimitive(s.slot), "id" to JsonPrimitive(s.id))
    private fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))
    private fun number(value: Double) = JsonPrimitive(if (value == kotlin.math.floor(value) && kotlin.math.abs(value) < 1e15) value.toLong() else value)


    private fun associationJson(a: Association) = JsonObject(
        buildMap {
            put("core", JsonPrimitive(a.core)); put("anchor", JsonPrimitive(a.anchor)); put("remote", JsonPrimitive(a.remote)); put("bridges", strings(a.bridges))
            a.semanticDistance?.let { put("semanticDistance", number(it)) }
            a.embeddingRevision?.let { put("embeddingRevision", JsonPrimitive(it)) }
        },
    )

    private fun gapJson(g: Gap) = JsonObject(
        buildMap {
            put("anchor", JsonPrimitive(g.anchor)); put("remote", JsonPrimitive(g.remote)); put("bridges", strings(g.bridges))
            g.semanticDistance?.let { put("semanticDistance", number(it)) }
            g.embeddingRevision?.let { put("embeddingRevision", JsonPrimitive(it)) }
        },
    )

    suspend fun run(raw: StudyInput, env: StudyEnv): StudyResult {
        val plan = validate(raw)
        val feedback = env.ratings.toList()
        val initial = env.associations.toList()
        check(feedback.isNotEmpty()) { "Rate some existing prompts first; the learned-preference arm needs actual feedback." }
        val scheduleRng = studyRng(plan.seed)
        val runId = env.id()
        val slots = shuffle(ARMS.flatMap { arm -> (0 until plan.count).map { i -> Slot(arm, i + 1, env.id()) } }, scheduleRng)
        val states = ARMS.mapIndexed { i, arm ->
            val mixed = (plan.seed.toInt() xor ((i + 1) * 0x9e3779b9L.toInt())).toLong() and MAX_U32
            arm to ArmState(ArrayList(), initial, studyRng(mixed))
        }.toMap()
        val items = ArrayList<JsonElement>()
        val assignments = ArrayList<JsonElement>()
        val failures = ArrayList<JsonElement>()
        for ((index, slot) in slots.withIndex()) {
            env.onProgress(index + 1, slots.size)
            val state = states.getValue(slot.arm)
            try {
                var gap: Gap? = null
                var core: String
                if (slot.arm == "grammar") core = env.grammar(state.rng, state.recent.toList())
                else {
                    val active = if (slot.arm == "graph-preferences") feedback else emptyList()
                    if (slot.arm != "lfm") gap = env.choose(state.history, active, state.rng)
                    val ex = Feedback.examples(active)
                    core = env.local(LocalInput(gap, ex.liked, ex.rejected, state.recent.toList(), active.filter { it.reason.isNotEmpty() }))
                }
                if (JsText.isBlank(core) || core.contains(Grammar.SUFFIX) || core in state.recent) error("Invalid or repeated premise.")
                core = JsText.trim(core)
                state.recent.add(0, core)
                if (gap != null) state.history = remember(state.history, core, gap)
                items.add(JsonObject(mapOf("id" to JsonPrimitive(slot.id), "core" to JsonPrimitive(core), "prompt" to JsonPrimitive(core + " " + Grammar.SUFFIX))))
                assignments.add(JsonObject(slotJson(slot) + ("gap" to (gap?.let(::gapJson) ?: JsonNull))))
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error // cancellation is not a failed slot
            } catch (error: Exception) {
                failures.add(JsonObject(slotJson(slot) + ("error" to JsonPrimitive(error.message ?: error.toString()))))
            }
        }
        val blind = JsonObject(
            mapOf(
                "schema" to JsonPrimitive(1), "study" to JsonPrimitive(runId), "provider" to JsonPrimitive(plan.provider), "version" to JsonPrimitive(plan.version),
                "settings" to plan.settings, "seeds" to JsonArray(plan.seeds.map(::JsonPrimitive)), "suffix" to JsonPrimitive(Grammar.SUFFIX), "prompts" to JsonArray(items),
            ),
        )
        val key = JsonObject(
            mapOf(
                "schema" to JsonPrimitive(1), "study" to JsonPrimitive(runId), "plannedPerArm" to JsonPrimitive(plan.count), "studySeed" to JsonPrimitive(plan.seed),
                "feedbackCount" to JsonPrimitive(feedback.size), "initialAssociationCount" to JsonPrimitive(initial.size),
                "feedbackSnapshot" to Feedback.toJson(feedback), "initialAssociationSnapshot" to JsonArray(initial.map(::associationJson)),
                "assignments" to JsonArray(assignments), "failures" to JsonArray(failures),
            ),
        )
        return StudyResult(blind, key)
    }
}

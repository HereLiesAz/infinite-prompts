package com.hereliesaz.infiniteprompts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** One current vote on an exact trimmed premise, with an optional user's explanation of that vote. */
data class Rating(val core: String, val vote: Int, val reason: String = "")

/** Source of uniform values in [0, 1); injected so every client and test can be deterministic. */
typealias Rng = () -> Double

/**
 * Local, reversible preference evidence, ported from app/feedback.mjs. Bookmarks are deliberately not
 * training labels. Behavior, including the order in which scores are summed, matches the JavaScript.
 */
object Feedback {
    const val RATING_KEY = "otherwise.ratings"
    const val MAX_RATINGS = 1000
    const val MAX_REASON = 500

    private fun vote(value: JsonElement?): Int? {
        val primitive = value as? JsonPrimitive ?: return null
        if (primitive.isString) return null
        return when (primitive.doubleOrNull) {
            1.0 -> 1
            -1.0 -> -1
            else -> null
        }
    }

    /**
     * Normalize persisted data and migrate only explicit legacy negative feedback. An existing empty
     * list is intentional: cleared votes are not resurrected.
     */
    fun loadRatings(saved: JsonElement?, legacyRejected: JsonElement? = null): List<Rating> {
        val records: List<JsonElement> = when {
            saved is JsonArray -> saved
            legacyRejected is JsonArray -> legacyRejected.map { core -> JsonObject(mapOf("core" to core, "vote" to JsonPrimitive(-1))) }
            else -> emptyList()
        }
        val seen = HashSet<String>()
        val result = ArrayList<Rating>()
        for (row in records) {
            val obj = row as? JsonObject ?: continue
            val coreValue = obj["core"] as? JsonPrimitive ?: continue
            if (!coreValue.isString) continue
            val v = vote(obj["vote"]) ?: continue
            val core = JsText.trim(coreValue.content)
            if (core.isEmpty() || !seen.add(core)) continue
            val reason = (obj["reason"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            result.add(Rating(core, v, normalizeReason(reason)))
            if (result.size == MAX_RATINGS) break
        }
        return result
    }

    /** One current vote per exact trimmed premise; repeat the same vote to clear it. */
    fun rate(ratings: List<Rating>, text: String, vote: Int): List<Rating> {
        val core = JsText.trim(text)
        if (core.isEmpty() || (vote != 1 && vote != -1)) return ratings
        val previous = ratings.firstOrNull { it.core == core }
        val rest = ratings.filter { it.core != core }
        return if (previous?.vote == vote) rest else (listOf(Rating(core, vote)) + rest).take(MAX_RATINGS)
    }

    private fun normalizeReason(text: String) = JsText.trim(text).take(MAX_REASON)

    /** Edit or clear an existing vote's reason without changing its sentiment. No reason creates a vote. */
    fun explain(ratings: List<Rating>, text: String, reason: String): List<Rating> {
        val core = JsText.trim(text)
        return ratings.map { if (it.core == core) it.copy(reason = normalizeReason(reason)) else it }
    }

    /** Retract both a vote and its explanation, leaving other feedback untouched. */
    fun clear(ratings: List<Rating>, text: String): List<Rating> =
        ratings.filter { it.core != JsText.trim(text) }

    /** Preserve the existing wire shape when no explanation is present. */
    fun toJson(ratings: List<Rating>): JsonArray = JsonArray(ratings.map {
        JsonObject(mapOf("core" to JsonPrimitive(it.core), "vote" to JsonPrimitive(it.vote)) +
            if (it.reason.isNotEmpty()) mapOf("reason" to JsonPrimitive(it.reason)) else emptyMap())
    })

    data class Examples(val liked: List<String>, val rejected: List<String>)

    /** Explicit examples in most-recent-first order. */
    fun examples(ratings: List<Rating>) = Examples(
        liked = ratings.filter { it.vote == 1 }.map { it.core },
        rejected = ratings.filter { it.vote == -1 }.map { it.core },
    )

    // Function words contribute little evidence about conceptual preference.
    private val STOP = ("the a an and or of to in on at by for from with without that this those these it its is was were be been being " +
        "had has have as but not no nor all any one some what when where why how which who whose would could should can may might will " +
        "than then once after before while only there so too very").split(' ').toSet()
    private val WORD = Regex("[\\p{L}\\p{N}]+")

    private fun features(text: String): Set<String> {
        val words = WORD.findAll(text.lowercase()).map { it.value }.filter { it.length > 2 && it !in STOP }.toList()
        val result = LinkedHashSet<String>()
        words.forEach { result.add("w:$it") }
        words.drop(1).forEachIndexed { i, word -> result.add("p:${words[i]} $word") }
        return result
    }

    /**
     * Learn a smoothed signed association for each word or phrase from unique rated premises. Recomputed
     * from current votes, so changing or clearing a vote also removes its influence. Unseen features have
     * zero preference. A lexical heuristic, not semantic embeddings.
     */
    fun preferenceScorer(ratings: List<Rating>): (String) -> Double {
        val sums = HashMap<String, Int>()
        val counts = HashMap<String, Int>()
        for ((core, vote) in ratings) for (feature in features(core)) {
            sums[feature] = (sums[feature] ?: 0) + vote
            counts[feature] = (counts[feature] ?: 0) + 1
        }
        return { core ->
            val keys = features(core)
            var score = 0.0
            for (key in keys) {
                val count = counts[key]
                if (count != null) score += sums.getValue(key).toDouble() / (count + 2)
            }
            if (keys.isEmpty()) 0.0 else score / keys.size
        }
    }

    /**
     * Retain unbiased exploration and random tie-breaking; every candidate remains eligible. The caller
     * supplies distinct, already validated grammar candidates.
     */
    fun prefer(candidates: List<Candidate>, ratings: List<Rating>, rng: Rng): Candidate {
        if (ratings.isEmpty() || candidates.size == 1 || rng() < 0.2) return candidates[0]
        val score = preferenceScorer(ratings)
        var best = candidates[0]
        var bestScore = score(best.core)
        var ties = 1
        for (candidate in candidates.drop(1)) {
            val value = score(candidate.core)
            if (value > bestScore) {
                best = candidate; bestScore = value; ties = 1
            } else if (value == bestScore && rng() < 1.0 / ++ties) best = candidate
        }
        return best
    }
}

/**
 * A single persisted inverse edit for either feedback list. Rows are existing serialized evidence,
 * not new training examples. Compare the expected current row before applying an undo; this keeps
 * an interrupted storage write from retracting a different rating. The old position and evicted
 * tail restore recency order as well as the previous vote/reason.
 */
internal object FeedbackUndo {
    const val KEY = "otherwise.feedbackUndo"
    const val PROMPT = "prompt"
    const val PHOTO = "photo"

    private fun id(row: JsonElement, field: String): String? =
        ((row as? JsonObject)?.get(field) as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun create(kind: String, field: String, key: String, before: JsonArray, after: JsonArray): JsonObject {
        val position = before.indexOfFirst { id(it, field) == key }
        val prior = before.getOrNull(position)
        val current = after.firstOrNull { id(it, field) == key }
        val afterIds = after.mapNotNull { id(it, field) }.toSet()
        val evicted = before.filter { id(it, field) != key && id(it, field) !in afterIds }
        return JsonObject(mapOf(
            "kind" to JsonPrimitive(kind), "key" to JsonPrimitive(key), "position" to JsonPrimitive(position),
            "prior" to (prior ?: kotlinx.serialization.json.JsonNull),
            "expected" to (current ?: kotlinx.serialization.json.JsonNull),
            "evicted" to JsonArray(evicted),
        ))
    }

    fun kind(undo: JsonObject?) = (undo?.get("kind") as? JsonPrimitive)?.content

    fun apply(undo: JsonObject, field: String, rows: JsonArray): JsonArray? {
        val key = (undo["key"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val prior = undo["prior"] ?: return null
        val expected = undo["expected"] ?: return null
        val index = (undo["position"] as? JsonPrimitive)?.intOrNull ?: return null
        val evicted = undo["evicted"] as? JsonArray ?: return null
        if (evicted.size > 1 || (prior != kotlinx.serialization.json.JsonNull && id(prior, field) != key)) return null
        val actual = rows.firstOrNull { id(it, field) == key } ?: kotlinx.serialization.json.JsonNull
        if (actual != expected) return null
        val restored = rows.filter { id(it, field) != key }.toMutableList()
        if (prior != kotlinx.serialization.json.JsonNull) {
            if (index !in 0..restored.size) return null
            restored.add(index, prior)
        } else if (index != -1) return null
        for (row in evicted) {
            val evictedId = id(row, field) ?: return null
            if (evictedId == key || restored.any { id(it, field) == evictedId }) return null
            restored.add(row)
        }
        return JsonArray(restored)
    }
}

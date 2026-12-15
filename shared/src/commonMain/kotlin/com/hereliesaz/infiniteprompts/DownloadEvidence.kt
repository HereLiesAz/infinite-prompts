package com.hereliesaz.infiniteprompts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** A confirmed composer fill and click for an exact prompt. */
/** [suffix] is the style suffix the prompt ended with when it was sent: the fixed one unless the user edited it. */
data class Dispatch(val id: String, val provider: String, val prompt: String, val suffix: String = Grammar.SUFFIX)

/** A completed image-download candidate; [attribution] is set only by explicit user association. */
data class Download(val id: String, val filename: String, val bytes: Long, val attribution: Dispatch?)

/** The completion event a guest reports; CDP metadata is not proof of image contents or of a prompt. */
data class DownloadRecord(val id: String, val filename: String, val bytes: Long)

/**
 * An explicitly selected image, keyed by its provider-resource fingerprint. A user must
 * identify its actual originating dispatch. The immutable dispatch survives history pruning.
 * Image contents and resource URLs are never model inputs or persisted.
 */
data class PhotoRating(val digest: String, val attribution: Dispatch, val vote: Int, val reason: String = "")

data class DownloadEvidenceState(
    val dispatches: List<Dispatch> = emptyList(),
    val downloads: List<Download> = emptyList(),
    val photos: List<PhotoRating> = emptyList(),
)

/**
 * Download evidence, ported from app/download-evidence.mjs. Positive only after explicit attribution to an
 * actual originating prompt; repeated saves never multiply labels; explicit dislikes override; absent
 * downloads are unknown, never negative.
 */
object DownloadEvidence {
    const val KEY = "otherwise.downloadEvidence"
    const val LIMIT = 1000
    private val DIGEST = Regex("^[0-9a-f]{64}$")
    private val ID = Regex("^[A-Za-z0-9-]{1,100}$")
    private val FILENAME_BAD = Regex("[/\\\\\\u0000-\\u001f]")
    private val IMAGE = Regex("\\.(png|jpe?g|webp|avif|gif|bmp|tiff?)$", RegexOption.IGNORE_CASE)

    fun validDownload(row: DownloadRecord) =
        ID.matches(row.id) && row.filename.length <= 255 && !FILENAME_BAD.containsMatchIn(row.filename) &&
            IMAGE.containsMatchIn(row.filename) && row.bytes > 0 && row.bytes <= 9_007_199_254_740_991L

    /** The prompt must be a non-empty premise followed by exactly the suffix it was sent with. */
    fun validDispatch(row: Dispatch) =
        row.id.length <= 100 && Providers.get(row.provider) != null && row.suffix.isNotBlank() && row.prompt.endsWith(" " + row.suffix) &&
            row.prompt.length <= 8000 && core(row.prompt, row.suffix).isNotEmpty()

    /** The premise a dispatched prompt was built from. */
    fun core(prompt: String, suffix: String = Grammar.SUFFIX) = JsText.trim(prompt.dropLast(suffix.length))

    private fun str(o: JsonObject, key: String): String? = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun dispatchOf(element: JsonElement?): Dispatch? {
        val o = element as? JsonObject ?: return null
        val d = Dispatch(str(o, "id") ?: return null, str(o, "provider") ?: return null, str(o, "prompt") ?: return null, str(o, "suffix") ?: Grammar.SUFFIX)
        return d.takeIf(::validDispatch)
    }

    /**
     * Normalize persisted records without inventing attribution. The prompt is preserved inside the linked
     * download itself, so pruning the dispatch list cannot lose training evidence.
     */
    fun load(saved: JsonElement?): DownloadEvidenceState {
        val obj = saved as? JsonObject ?: return DownloadEvidenceState()
        val dispatches = ArrayList<Dispatch>()
        val ids = HashSet<String>()
        for (row in obj["dispatches"] as? JsonArray ?: emptyList<JsonElement>()) {
            val d = dispatchOf(row) ?: continue
            if (!ids.add(d.id)) continue
            dispatches.add(d)
            if (dispatches.size == LIMIT) break
        }
        val downloads = ArrayList<Download>()
        val seen = HashSet<String>()
        for (row in obj["downloads"] as? JsonArray ?: emptyList<JsonElement>()) {
            val o = row as? JsonObject ?: continue
            val bytes = (o["bytes"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            if (bytes == null || bytes != kotlin.math.floor(bytes)) continue
            val record = DownloadRecord(str(o, "id") ?: continue, str(o, "filename") ?: continue, bytes.toLong())
            if (!validDownload(record) || !seen.add(record.id)) continue
            downloads.add(Download(record.id, record.filename, record.bytes, dispatchOf(o["attribution"])))
            if (downloads.size == LIMIT) break
        }
        val photos = ArrayList<PhotoRating>()
        val photoIds = HashSet<String>()
        for (row in obj["photos"] as? JsonArray ?: emptyList<JsonElement>()) {
            val o = row as? JsonObject ?: continue
            val digest = str(o, "digest") ?: continue
            val vote = (o["vote"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            val attribution = dispatchOf(o["attribution"]) ?: continue
            if (!DIGEST.matches(digest) || (vote != 1.0 && vote != -1.0) || !photoIds.add(digest)) continue
            photos.add(PhotoRating(digest, attribution, if (vote == 1.0) 1 else -1, JsText.trim(str(o, "reason").orEmpty()).take(Feedback.MAX_REASON)))
            if (photos.size == LIMIT) break
        }
        return DownloadEvidenceState(dispatches, downloads, photos)
    }

    fun toJson(state: DownloadEvidenceState): JsonElement = JsonObject(
        mapOf(
            "dispatches" to JsonArray(state.dispatches.map(::dispatchJson)),
            "downloads" to JsonArray(
                state.downloads.map {
                    JsonObject(
                        mapOf(
                            "id" to JsonPrimitive(it.id), "filename" to JsonPrimitive(it.filename), "bytes" to JsonPrimitive(it.bytes),
                            "attribution" to (it.attribution?.let(::dispatchJson) ?: JsonNull),
                        ),
                    )
                },
            ),
        ) + if (state.photos.isEmpty()) emptyMap() else mapOf(
            "photos" to photoJson(state.photos)
        ),
    )

    /** Photo rows share the same serialization for storage and undo. */
    internal fun photoJson(photos: List<PhotoRating>): JsonArray = JsonArray(photos.map {
        JsonObject(mapOf("digest" to JsonPrimitive(it.digest), "attribution" to dispatchJson(it.attribution), "vote" to JsonPrimitive(it.vote)) + if (it.reason.isNotEmpty()) mapOf("reason" to JsonPrimitive(it.reason)) else emptyMap())
    })

    /** The suffix is written only when it is not the fixed one, so records of default sends keep their original shape. */
    private fun dispatchJson(d: Dispatch) = JsonObject(
        mapOf("id" to JsonPrimitive(d.id), "provider" to JsonPrimitive(d.provider), "prompt" to JsonPrimitive(d.prompt)) +
            if (d.suffix != Grammar.SUFFIX) mapOf("suffix" to JsonPrimitive(d.suffix)) else emptyMap(),
    )

    /** Retain only a confirmed composer fill/click, not a queued or failed request. */
    fun recordDispatch(state: DownloadEvidenceState, row: Dispatch): DownloadEvidenceState =
        if (!validDispatch(row) || state.dispatches.any { it.id == row.id }) state
        else state.copy(dispatches = (listOf(row) + state.dispatches).take(LIMIT))

    /** Deduplicate completion events, and never bind them to the latest editor text. */
    fun recordDownload(state: DownloadEvidenceState, row: DownloadRecord): DownloadEvidenceState =
        if (!validDownload(row) || state.downloads.any { it.id == row.id }) state
        else state.copy(downloads = (listOf(Download(row.id, row.filename, row.bytes, null)) + state.downloads).take(LIMIT))

    /** Explicitly connect a completed image candidate to its actual dispatched prompt; null unlinks it. */
    fun attributeDownload(state: DownloadEvidenceState, id: String, dispatchId: String?): DownloadEvidenceState {
        val attribution = if (dispatchId == null) null else state.dispatches.firstOrNull { it.id == dispatchId } ?: return state
        if (state.downloads.none { it.id == id }) return state
        return state.copy(downloads = state.downloads.map { if (it.id == id) it.copy(attribution = attribution) else it })
    }

    fun removeDownload(state: DownloadEvidenceState, id: String) = state.copy(downloads = state.downloads.filter { it.id != id })

    /**
     * Rate a selected photo against an explicitly identified dispatch. Re-rating the same resource fingerprint
     * replaces its vote/attribution; no duplicate label is created. A previously rated photo can
     * still be reversed if its dispatch has aged out of history.
     */
    fun ratePhoto(state: DownloadEvidenceState, digest: String, dispatchId: String, vote: Int, reason: String = ""): DownloadEvidenceState {
        if (!DIGEST.matches(digest) || vote !in listOf(-1, 1)) return state
        val old = state.photos.firstOrNull { it.digest == digest }
        val attribution = state.dispatches.firstOrNull { it.id == dispatchId }
            ?: old?.attribution?.takeIf { it.id == dispatchId } ?: return state
        val row = PhotoRating(digest, attribution, vote, JsText.trim(reason).take(Feedback.MAX_REASON))
        if (row == old) return state
        return state.copy(photos = (listOf(row) + state.photos.filter { it.digest != digest }).take(LIMIT))
    }

    /** Undo a photo rating completely. No photo data or original file is deleted. */
    fun clearPhoto(state: DownloadEvidenceState, digest: String): DownloadEvidenceState =
        state.copy(photos = state.photos.filter { it.digest != digest })

    /**
     * Each exact core gets at most one label. Explicit prompt votes (including their reasons) win;
     * otherwise distinct explicitly rated photos vote by majority, with ties neutral. A photo-rated
     * core cannot regain an implicit download like while those photo votes are present. Unrated
     * attributed downloads retain their former positive signal. No observation is never a dislike.
     */
    fun effectiveRatings(explicit: List<Rating>, state: DownloadEvidenceState): List<Rating> {
        val result = ArrayList<Rating>()
        val known = HashSet<String>()
        val votes = explicit.associateBy { it.core }
        val photoVotes = state.photos.distinctBy { it.digest }.groupBy { core(it.attribution.prompt, it.attribution.suffix) }
        for (row in state.downloads) {
            val attribution = row.attribution ?: continue
            val c = core(attribution.prompt, attribution.suffix)
            if (c in photoVotes || votes[c]?.vote == -1 || !known.add(c)) continue
            result.add(votes[c] ?: Rating(c, 1))
        }
        for ((c, photos) in photoVotes) {
            if (c in votes || !known.add(c)) continue
            val sum = photos.sumOf { it.vote }
            if (sum != 0) result.add(Rating(c, if (sum > 0) 1 else -1))
        }
        for (row in explicit) if (known.add(row.core)) result.add(row)
        return result
    }
}

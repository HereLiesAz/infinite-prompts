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

data class DownloadEvidenceState(val dispatches: List<Dispatch> = emptyList(), val downloads: List<Download> = emptyList())

/**
 * Download evidence, ported from app/download-evidence.mjs. Positive only after explicit attribution to an
 * actual originating prompt; repeated saves never multiply labels; explicit dislikes override; absent
 * downloads are unknown, never negative.
 */
object DownloadEvidence {
    const val KEY = "otherwise.downloadEvidence"
    const val LIMIT = 1000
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
        return DownloadEvidenceState(dispatches, downloads)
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
        ),
    )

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
     * One implicit positive example per exact attributed core, regardless of repeated saves. Explicit votes
     * always win. Not downloading is not a negative label.
     */
    fun effectiveRatings(explicit: List<Rating>, state: DownloadEvidenceState): List<Rating> {
        val result = ArrayList<Rating>()
        val known = HashSet<String>()
        val votes = explicit.associate { it.core to it.vote }
        for (row in state.downloads) {
            val attribution = row.attribution ?: continue
            val c = core(attribution.prompt, attribution.suffix)
            if (c !in known && votes[c] != -1) { known.add(c); result.add(Rating(c, 1)) }
        }
        for (row in explicit) if (known.add(row.core)) result.add(row)
        return result
    }
}

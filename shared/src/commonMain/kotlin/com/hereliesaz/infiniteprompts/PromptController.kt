package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Persistent string storage. Keys are the PWA's `otherwise.*` identifiers, which are persistence names, not product names. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

data class PromptState(
    val premise: String = "",
    val family: String = "any",
    val kept: List<String> = emptyList(),
    val ratings: List<Rating> = emptyList(),
    val evidence: DownloadEvidenceState = DownloadEvidenceState(),
    val provider: String = "midjourney",
    val status: String = "",
    val sending: Boolean = false,
    /** "pattern" (grammar), or an on-device model mode: "lfm" (graph + model), "hybrid" (graph + grammar seed), "adaptive" (hybrid with more feedback). */
    val mode: String = "pattern",
    /** The saved chunks the suffix chips show. */
    val chunks: List<String> = SuffixChunks.DEFAULTS,
    /** What the suffix box holds, as typed (may be blank while editing). */
    val suffix: String = Grammar.SUFFIX,
    /** Whether the most recent persisted feedback edit can be undone. */
    val canUndoFeedback: Boolean = false,
    /** How premises are built. */
    val recipe: Recipe = Recipe(),
    /** A rewrite waiting for the user's approval; nothing uses it until accepted. */
    val proposal: RecipeRewriter.Proposal? = null,
    val rewriting: Boolean = false,
    /** What the recipe screen last reported. */
    val recipeNote: String = "",
) {
    /** The style suffix added to every premise sent: what the user typed, or the fixed one while the box is blank. */
    val activeSuffix get() = JsText.trim(suffix).ifEmpty { Grammar.SUFFIX }
    /** The premise without a pasted-back suffix, so saves, votes and sends never double it. */
    val core: String get() {
        var text = JsText.trim(premise)
        while (true) {
            val suffix = listOf(activeSuffix, Grammar.SUFFIX).firstOrNull { s ->
                if (!text.endsWith(s)) return@firstOrNull false
                // A typed suffix may be one ordinary word: strip it only where a sent premise ends.
                s == Grammar.SUFFIX || JsText.trim(text.dropLast(s.length)).let { it.isEmpty() || it.last() in ".!?\"”" }
            } ?: return text
            text = JsText.trim(text.dropLast(suffix.length))
        }
    }
    val favorited get() = core in kept
    val vote: Int? get() = ratings.firstOrNull { it.core == core }?.vote
}

/**
 * Everything the prompt panel does, with no UI in it: generation (grammar mode), favorites, reversible votes,
 * download attribution and the one dispatch path. Ported from app/app.mjs; the Compose screens only render
 * [state] and call these methods. Graph and local-model generation join through the same [generate] seam.
 */
class PromptController(
    private val scope: CoroutineScope,
    transport: WorkspaceTransport,
    newId: () -> String,
    private val store: KeyValueStore,
    private val rng: Rng,
) {
    /** The on-device model, once installed. Null means "lfm" mode fails visibly; it never falls back to the grammar. */
    var engine: InferenceEngine? = null

    /** The concept graph the structural modes read; null until the host has loaded and validated the catalog. */
    var graph: GraphEngine? = null
        set(value) { field = value; associations = value?.let { GraphEngine.loadHistory(load(GraphEngine.KEY), it.catalog) } ?: emptyList() }
    private var associations: List<Association> = emptyList()

    /** The recorded provenance of generated premises, for the blind study's isolated copy. */
    fun associationSnapshot(): List<Association> = associations

    companion object {
        const val KEPT_KEY = "otherwise.kept"
        const val RECENT_KEY = "otherwise.recent"
        const val REJECTED_KEY = "otherwise.rejected"
        const val TARGET_KEY = "otherwise.target"
        const val MODE_KEY = "otherwise.mode"
        const val SUFFIX_KEY = "otherwise.suffix"
        const val CHUNKS_KEY = "otherwise.suffixChunks"
        const val EXPORT_NAME = "infinite-prompts.txt"
        private const val RECENT_LIMIT = 500
        val MODES = listOf("pattern", "lfm", "hybrid", "adaptive")
    }

    private fun load(key: String): JsonElement? = store.get(key)?.let { try { Json.parseToJsonElement(it) } catch (_: Exception) { null } }
    private fun strings(key: String): List<String> = (load(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()
    private fun save(key: String, value: JsonElement) = store.put(key, value.toString())
    private fun saveStrings(key: String, values: List<String>) = save(key, JsonArray(values.map(::JsonPrimitive)))

    private var feedbackUndo = load(FeedbackUndo.KEY) as? JsonObject
    private var recent: List<String> = strings(RECENT_KEY)
    private val _state = MutableStateFlow(
        PromptState(
            kept = strings(KEPT_KEY),
            ratings = Feedback.loadRatings(load(Feedback.RATING_KEY), load(REJECTED_KEY)),
            recipe = store.get(Recipe.KEY)?.let { try { Recipe.parse(it) } catch (_: IllegalArgumentException) { null } } ?: Recipe(),
            canUndoFeedback = FeedbackUndo.kind(feedbackUndo) in listOf(FeedbackUndo.PROMPT, FeedbackUndo.PHOTO),
            evidence = DownloadEvidence.load(load(DownloadEvidence.KEY)),
            provider = (load(TARGET_KEY) as? JsonPrimitive)?.takeIf { it.isString && Providers.get(it.content) != null }?.content ?: "midjourney",
            mode = (load(MODE_KEY) as? JsonPrimitive)?.takeIf { it.isString && it.content in MODES && it.content != "pattern" }?.content ?: "pattern",
            chunks = (load(CHUNKS_KEY) as? JsonArray)?.let { strings(CHUNKS_KEY) } ?: SuffixChunks.DEFAULTS,
            suffix = (load(SUFFIX_KEY) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: Grammar.SUFFIX,
        ),
    )
    val state: StateFlow<PromptState> = _state

    // Capture the exact authored suffix at dispatch, not whatever is in the editor when the click returns.
    private var dispatchSuffix: String? = null
    val workspace = Workspace(
        scope, transport, newId,
        onDispatch = { row -> dispatchSuffix?.let { suffix -> writeEvidence(DownloadEvidence.recordDispatch(_state.value.evidence, row.copy(suffix = suffix))) } },
        onDownload = { row -> writeEvidence(DownloadEvidence.recordDownload(_state.value.evidence, row)) },
    )

    /** The workspace message current when [PromptState.status] was last set; a later workspace message wins in [statusLine]. */
    private var statusSeen: String = ""

    private fun status(message: String) { statusSeen = workspace.state.value.message; _state.value = _state.value.copy(status = message) }
    /** Show a failure from a native action (export, download) in the panel status. */
    fun report(message: String) = status(message)
    private fun writeEvidence(value: DownloadEvidenceState) { _state.value = _state.value.copy(evidence = value); save(DownloadEvidence.KEY, DownloadEvidence.toJson(value)) }

    /** Implicit positives from attributed downloads join the explicit votes; explicit dislikes win. */
    fun learningRatings() = DownloadEvidence.effectiveRatings(_state.value.ratings, _state.value.evidence)

    fun setPremise(text: String) { _state.value = _state.value.copy(premise = text) }
    /** Edit the style suffix, as typed. Blank means the fixed one. Applies to the next send; a sent prompt keeps the suffix it went with. */
    fun setSuffix(text: String) {
        _state.value = _state.value.copy(suffix = text)
        store.put(SUFFIX_KEY, JsonPrimitive(text).toString())
    }
    /** Tap on a suffix chip: put that chunk into the suffix or take it out. */
    fun toggleChunk(chunk: String) = setSuffix(SuffixChunks.toggle(_state.value.suffix, chunk))

    /** Save a new chip; false leaves the existing list intact (blank, duplicate or oversized). */
    fun saveChunk(text: String): Boolean {
        val next = SuffixChunks.add(_state.value.chunks, text)
        if (next == _state.value.chunks) return false
        saveChunks(next)
        return true
    }

    /** Delete the saved chip only; the editable suffix remains the source of truth. */
    fun deleteChunk(chunk: String) = saveChunks(SuffixChunks.remove(_state.value.chunks, chunk))

    /** Persist chip order independently of the active suffix or premise. */
    fun moveChunk(chunk: String, toIndex: Int) = saveChunks(SuffixChunks.move(_state.value.chunks, chunk, toIndex))

    private fun saveChunks(next: List<String>) {
        if (next == _state.value.chunks) return
        _state.value = _state.value.copy(chunks = next)
        saveStrings(CHUNKS_KEY, next)
    }
    fun setFamily(family: String) { if (family == "any" || family in Grammar.families) _state.value = _state.value.copy(family = family) }
    fun setProvider(id: String) {
        if (Providers.get(id) == null) return
        // Changing providers locks the overlay and invalidates in-flight work: the live guest must never keep serving the old provider.
        val live = workspace.state.value.provider
        if (live != null && live != id) workspace.closeBrowser()
        _state.value = _state.value.copy(provider = id)
        store.put(TARGET_KEY, JsonPrimitive(id).toString())
    }

    /** [proposeRecipe] in the controller's scope, so closing the screen that asked does not lose the answer. */
    fun requestRecipe(direction: String, rewriter: RecipeRewriter) { scope.launch { proposeRecipe(direction, rewriter) } }

    /** Ask a free model to change the recipe as [direction] says. The result only waits in [PromptState.proposal]. */
    suspend fun proposeRecipe(direction: String, rewriter: RecipeRewriter) {
        if (_state.value.rewriting) return
        val base = _state.value.recipe
        _state.value = _state.value.copy(rewriting = true, proposal = null, recipeNote = "Asking a free model…")
        try {
            val proposal = rewriter.rewrite(base, direction, grammarOnly = _state.value.mode == "pattern")
            // A hand edit or reset while the model worked wins over its stale answer.
            _state.value = if (_state.value.recipe == base) _state.value.copy(proposal = proposal, recipeNote = "")
            else _state.value.copy(recipeNote = "The recipe changed meanwhile; ask again.")
        } catch (e: kotlinx.coroutines.CancellationException) { _state.value = _state.value.copy(recipeNote = ""); throw e }
        catch (e: Exception) { _state.value = _state.value.copy(recipeNote = e.message ?: "Could not change the recipe.") }
        finally { _state.value = _state.value.copy(rewriting = false) }
    }

    fun acceptProposal() { _state.value.proposal?.let { useRecipe(it.recipe, "Applied.") } }
    fun discardProposal() { _state.value = _state.value.copy(proposal = null, recipeNote = "") }

    /** Save a hand-edited recipe; false keeps the old one and says why. */
    fun editRecipe(json: String): Boolean = try {
        useRecipe(Recipe.parse(json), "Saved."); true
    } catch (e: IllegalArgumentException) { _state.value = _state.value.copy(recipeNote = e.message.orEmpty()); false }

    fun resetRecipe() = useRecipe(Recipe(), "Back to the default.")

    private fun useRecipe(recipe: Recipe, note: String) {
        store.put(Recipe.KEY, recipe.toStored())
        _state.value = _state.value.copy(recipe = recipe, proposal = null, recipeNote = note)
    }

    private fun procedural(): String {
        val learned = learningRatings()
        val rejected = Feedback.examples(learned).rejected
        val family = _state.value.family
        val recipe = _state.value.recipe
        return try { Grammar.generate(family, rng, recent + rejected, learned, recipe).core }
        catch (_: IllegalStateException) { Grammar.generate(family, rng, recent.take(20) + rejected, learned, recipe).core }
    }

    private fun display(core: String) {
        recent = (listOf(core) + recent).take(RECENT_LIMIT)
        saveStrings(RECENT_KEY, recent)
        _state.value = _state.value.copy(premise = core)
    }

    fun setMode(mode: String) { if (mode in MODES) { _state.value = _state.value.copy(mode = mode); store.put(MODE_KEY, JsonPrimitive(mode).toString()) } }

    /**
     * Generate with the selected mode (app/app.mjs `fresh`). The model modes pick a least-used structural gap, give
     * the model the gap and the current feedback (a grammar seed too, for hybrid and adaptive), and record the
     * association only for a premise that was actually produced. The local model is slow; a session change while it
     * runs discards the result. A failure is reported and nothing is substituted: a fallback is never sent.
     */
    suspend fun generateSelected(session: Int?): Boolean {
        val mode = _state.value.mode
        if (mode == "pattern") return generate(session)
        if (session == null || workspace.session() != session) return false
        val model = engine ?: run { status("The local model is not installed."); return false }
        val concepts = graph ?: run { status("The concept graph is not loaded."); return false }
        return try {
            status("Finding a remote conceptual association…")
            val learned = learningRatings()
            val examples = Feedback.examples(learned)
            val seed = if (mode == "lfm") "" else procedural()
            val gap = concepts.next(associations, learned, rng)
            if (workspace.session() != session) return false
            status("Generating on this device…")
            val premise = model.generate(LocalInput(gap, examples.liked, examples.rejected, recent, learned.filter { it.reason.isNotEmpty() }, _state.value.evidence.photos.filter { it.reason.isNotEmpty() }, _state.value.recipe), mode, seed)
            if (workspace.session() != session) return false
            display(premise)
            associations = GraphEngine.remember(associations, premise, gap)
            save(GraphEngine.KEY, GraphEngine.toJson(associations))
            status("Generated on device from a structural gap."); true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { status(e.message ?: "Could not generate a premise."); false }
    }

    /** Fill the premise with a fresh one. Fails visibly; a fallback is never sent automatically. */
    fun generate(session: Int?): Boolean {
        if (session == null || workspace.session() != session) return false
        return try { display(procedural()); status(""); true } catch (e: Exception) { status(e.message ?: "Could not generate a premise."); false }
    }

    fun toggleFavorite() {
        val core = _state.value.core
        if (core.isEmpty()) return
        val was = core in _state.value.kept
        val kept = if (was) _state.value.kept.filter { it != core } else listOf(core) + _state.value.kept
        saveStrings(KEPT_KEY, kept)
        status(if (was) "Removed from favorites." else "Added to favorites.")
        _state.value = _state.value.copy(kept = kept)
    }

    fun removeFavorite(core: String) {
        val kept = _state.value.kept.filter { it != core }
        saveStrings(KEPT_KEY, kept)
        _state.value = _state.value.copy(kept = kept)
    }

    /** A reversible vote on the exact current premise, independent of favorites. */
    fun vote(vote: Int) = voteOn(_state.value.core, vote)

    /** Rate a reviewed historical premise without replacing or sending the editor's current premise. */
    fun voteOn(core: String, vote: Int) {
        if (JsText.trim(core).isEmpty() || vote !in listOf(-1, 1)) return
        val ratings = Feedback.rate(_state.value.ratings, core, vote)
        writeRatings(ratings, JsText.trim(core))
        status(if (ratings.any { it.core == JsText.trim(core) }) (if (vote == 1) "Liked." else "Disliked.") else "Rating cleared.")
    }

    /** Persist a reason on a current vote; a blank reason retracts just the qualitative feedback. */
    fun explainVote(core: String, reason: String) = writeRatings(Feedback.explain(_state.value.ratings, core, reason), JsText.trim(core))

    /** Retract a saved prompt vote and its explanation, including their future learning effect. */
    fun clearVote(core: String) = writeRatings(Feedback.clear(_state.value.ratings, core), JsText.trim(core))

    private fun rememberUndo(undo: JsonObject?) {
        feedbackUndo = undo
        save(FeedbackUndo.KEY, undo ?: kotlinx.serialization.json.JsonNull)
        _state.value = _state.value.copy(canUndoFeedback = undo != null)
    }

    private fun writeRatings(ratings: List<Rating>, core: String) {
        val old = _state.value.ratings
        if (ratings == old) return
        val next = Feedback.toJson(ratings)
        rememberUndo(FeedbackUndo.create(FeedbackUndo.PROMPT, "core", core, Feedback.toJson(old), next))
        save(Feedback.RATING_KEY, next)
        _state.value = _state.value.copy(ratings = ratings)
    }

    /** Persist explicit photo feedback only against a user-selected originating dispatch. */
    fun ratePhoto(digest: String, dispatchId: String, vote: Int, reason: String = "") =
        writePhotoFeedback(DownloadEvidence.ratePhoto(_state.value.evidence, digest, dispatchId, vote, reason), digest)

    /** Retract photo feedback; original images and unrelated download evidence are untouched. */
    fun clearPhoto(digest: String) = writePhotoFeedback(DownloadEvidence.clearPhoto(_state.value.evidence, digest), digest)

    private fun writePhotoFeedback(next: DownloadEvidenceState, digest: String) {
        val old = _state.value.evidence
        if (next.photos == old.photos) return
        rememberUndo(FeedbackUndo.create(FeedbackUndo.PHOTO, "digest", digest,
            DownloadEvidence.photoJson(old.photos), DownloadEvidence.photoJson(next.photos)))
        writeEvidence(next)
    }

    /** Undo the last feedback edit, even after restarting; do not rewind other editor or download state. */
    fun undoFeedback() {
        val undo = feedbackUndo ?: return
        when (FeedbackUndo.kind(undo)) {
            FeedbackUndo.PROMPT -> {
                val restored = FeedbackUndo.apply(undo, "core", Feedback.toJson(_state.value.ratings))
                if (restored != null) {
                    val ratings = Feedback.loadRatings(restored)
                    save(Feedback.RATING_KEY, Feedback.toJson(ratings))
                    _state.value = _state.value.copy(ratings = ratings)
                }
            }
            FeedbackUndo.PHOTO -> {
                val evidence = _state.value.evidence
                val restored = FeedbackUndo.apply(undo, "digest", DownloadEvidence.photoJson(evidence.photos))
                if (restored != null) {
                    val photos = DownloadEvidence.load(JsonObject(mapOf("photos" to restored))).photos
                    writeEvidence(evidence.copy(photos = photos))
                }
            }
        }
        rememberUndo(null)
    }

    /** Explicitly associate a completed download with the prompt that actually produced it; null unlinks. */
    fun attribute(downloadId: String, dispatchId: String?) = writeEvidence(DownloadEvidence.attributeDownload(_state.value.evidence, downloadId, dispatchId))
    fun removeDownload(downloadId: String) = writeEvidence(DownloadEvidence.removeDownload(_state.value.evidence, downloadId))

    fun exportText(): String = _state.value.kept.joinToString("\n\n") { "$it ${_state.value.activeSuffix}" }

    private fun currentPrompt(): String {
        val core = _state.value.core
        if (core.isEmpty()) throw WorkspaceError("Generate or enter a premise first.")
        return "$core ${_state.value.activeSuffix}"
    }

    /**
     * The sole production dispatch path: a confirmed live page, one explicit user action, no automatic retry
     * and no queued submission after a session change.
     */
    suspend fun send(generateNew: Boolean) {
        val session = workspace.session()
        if (session == null || _state.value.sending) { status("Sign in to the live provider before sending."); return }
        _state.value = _state.value.copy(sending = true)
        try {
            if (generateNew && !generateSelected(session)) return
            if (workspace.session() != session) return
            val text = currentPrompt()
            dispatchSuffix = _state.value.activeSuffix
            workspace.send(text, session)
        } catch (e: WorkspaceError) {
            status(e.message.orEmpty())
        } finally {
            dispatchSuffix = null
            _state.value = _state.value.copy(sending = false)
        }
    }

    /** Status line for display: the panel status, unless the workspace has reported something newer since it was set. */
    fun statusLine(): String {
        val panel = _state.value.status
        val message = workspace.state.value.message
        return if (panel.isNotEmpty() && message == statusSeen) panel else message
    }
}

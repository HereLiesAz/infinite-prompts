package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** What the study screen shows. [blind] and [key] are the two files of the last successful run. */
data class StudyUiState(
    val running: Boolean = false,
    val message: String = "",
    val blind: JsonObject? = null,
    val key: JsonObject? = null,
)

/**
 * The artistic-quality study screen's logic, ported from app/evaluation.mjs: it parses the form exactly as the web
 * form does, runs [EvaluationStudy] with the controller's real feedback, association history, local model and
 * concept graph, and keeps the previous result when a run fails or the provider session changes. Nothing is
 * submitted anywhere; the two files are exported by the host. Main thread only.
 */
class StudyController(private val controller: PromptController, private val newId: () -> String) {
    private val _state = MutableStateFlow(StudyUiState())
    val state: StateFlow<StudyUiState> = _state

    private fun set(message: String) { _state.value = _state.value.copy(message = message) }

    fun blindText(): String? = _state.value.blind?.let { pretty(it) }
    fun keyText(): String? = _state.value.key?.let { pretty(it) }
    private fun pretty(value: JsonObject) = Json { prettyPrint = true; prettyPrintIndent = "  " }.encodeToString(JsonObject.serializer(), value) + "\n"

    suspend fun start(count: String, studySeed: String, imageSeeds: String, provider: String, version: String, settings: String) {
        val active = controller.workspace.session()
        if (active == null) { set("Sign in to the live provider first."); return }
        if (_state.value.running) return
        val previous = _state.value
        _state.value = previous.copy(running = true)
        try {
            val model = controller.engine ?: error("The local model is not installed.")
            val concepts = controller.graph ?: error("The concept graph is not loaded.")
            val seeds = imageSeeds.split(',').map { it.trim() }
            if (seeds.any { s -> s.isEmpty() || !s.all { it in '0'..'9' } }) error("Use comma-separated integer seeds.")
            val parsed = try { Json.parseToJsonElement(settings) } catch (e: Exception) { error("Settings must be a JSON object.") }
            val input = StudyInput(
                count = count.trim().toIntOrNull() ?: error("Use 1–20 prompts per arm."),
                seeds = seeds.map { it.toLongOrNull() ?: error("Use comma-separated integer seeds.") },
                seed = studySeed.trim().toLongOrNull() ?: error("Study seed must be an unsigned 32-bit integer."),
                provider = provider, version = version,
                settings = parsed as? JsonObject ?: error("Settings must be a JSON object."),
            )
            val changed = "Provider session changed; study discarded."
            val result = EvaluationStudy.run(
                input,
                StudyEnv(
                    local = { local -> if (controller.workspace.session() != active) error("Provider session changed."); model.generate(local, "lfm", "") },
                    ratings = controller.learningRatings(),
                    associations = controller.associationSnapshot(),
                    onProgress = { i, n ->
                        if (controller.workspace.session() != active) error(changed)
                        set("Generating blinded prompt $i of $n…")
                    },
                    choose = { history, ratings, r -> concepts.next(history, ratings, r) },
                    id = newId,
                ),
            )
            if (controller.workspace.session() != active) error(changed)
            val prompts = (result.blind.getValue("prompts") as JsonArray).size
            val failed = (result.key.getValue("failures") as JsonArray).size
            val images = prompts * (result.blind.getValue("seeds") as JsonArray).size
            _state.value = StudyUiState(message = "$prompts successful prompts; $failed failed slots. Planned images: $images. Export both files.", blind = result.blind, key = result.key)
        } catch (e: kotlinx.coroutines.CancellationException) { _state.value = previous; throw e }
        catch (e: Exception) { _state.value = previous.copy(running = false, message = e.message ?: "The study failed.") }
    }
}

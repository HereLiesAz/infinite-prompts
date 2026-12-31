package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.flow.StateFlow

data class DownloadLearningStatus(
    val phase: Phase = Phase.IDLE,
    val completedSamples: Int = 0,
    val message: String = "",
    val workflow: InferredDownloadWorkflow? = null,
    val targetedElement: SemanticTarget? = null,
) {
    enum class Phase { IDLE, CAPTURING_FIRST, CAPTURING_SECOND, READY, FAILED }
}

/** Implemented only by a page engine with the isolated, native-initiated automation channel. */
interface DownloadAutomationHost {
    val downloadLearning: StateFlow<DownloadLearningStatus>
    /** Starts passive, in-memory observation for two user-performed downloads. No page action is initiated. */
    fun beginDownloadLearning(): Boolean
    fun cancelDownloadLearning()
    /** One-shot Orb hit test. Coordinates are not retained; only a unique semantic page element is returned. */
    fun inspectPageElementAt(point: ComposerTarget, onResult: (SemanticTarget?) -> Unit)
}

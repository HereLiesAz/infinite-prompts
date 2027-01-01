package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.flow.StateFlow

data class DownloadLearningStatus(
    val phase: Phase = Phase.IDLE,
    val completedSamples: Int = 0,
    val message: String = "",
    val workflow: InferredDownloadWorkflow? = null,
    val targetedElement: SemanticTarget? = null,
    val calibrationTarget: SemanticTarget? = null,
    val selectedImages: List<SemanticTarget> = emptyList(),
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val failedIndex: Int? = null,
) {
    enum class Phase {
        IDLE, CAPTURING_FIRST, CAPTURING_SECOND, CALIBRATING, READY,
        SELECTING_BATCH, RUNNING_CALIBRATION, RUNNING_BATCH, FAILED, COMPLETE
    }

    companion object { const val MAX_BATCH_ITEMS = 50 }
}

/** Implemented only by a page engine with the isolated, native-initiated automation channel. */
interface DownloadAutomationHost {
    val downloadLearning: StateFlow<DownloadLearningStatus>
    /** Starts passive, in-memory observation for two user-performed downloads. No page action is initiated. */
    fun beginDownloadLearning(): Boolean
    fun cancelDownloadLearning()
    /** One-shot Orb hit test. Coordinates are not retained; only a unique semantic page element is returned. */
    fun inspectPageElementAt(point: ComposerTarget, onResult: (SemanticTarget?) -> Unit)
    fun validateDownloadWorkflow(): Boolean
    fun beginBatchSelection(): Boolean
    fun clearBatchSelection()
    fun cancelBatchSelection()
    fun runBatch(): Boolean
    fun retryFailedBatchItem(): Boolean
    fun skipFailedBatchItem(): Boolean
    fun cancelBatchRun()
}

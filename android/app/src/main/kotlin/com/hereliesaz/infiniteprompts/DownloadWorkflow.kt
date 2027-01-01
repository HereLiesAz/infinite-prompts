package com.hereliesaz.infiniteprompts

/**
 * Bounded, value-free observations used to infer a site's visible image-download workflow.
 *
 * This model deliberately stores semantic labels and structure only. It has no URL, text-field value,
 * credential, page source, CSS selector, script, or coordinate field.
 */
data class SemanticAnchor(
    val tag: String,
    val role: String,
    val accessibleName: String?,
    val testId: String?,
)

data class SemanticTarget(
    val tag: String,
    val role: String,
    val accessibleName: String?,
    val testId: String?,
    val imageAlt: String?,
    val containsImage: Boolean,
    val ancestors: List<SemanticAnchor> = emptyList(),
) {
    fun isImageChoice(): Boolean = !isDownloadControl() && !isBackControl() &&
        (tag.equals("img", ignoreCase = true) || role.equals("img", ignoreCase = true) ||
            (tag.equals("a", ignoreCase = true) && containsImage))

    fun isBackControl(): Boolean = listOf(accessibleName, testId).any { value ->
        value.orEmpty().matches(Regex("(?i).*\\b(back|close|return)\\b.*"))
    }

    fun isInteractiveControl(): Boolean =
        tag.equals("button", ignoreCase = true) || tag.equals("a", ignoreCase = true) ||
            role.equals("button", ignoreCase = true) || role.equals("link", ignoreCase = true)

    fun isDownloadControl(): Boolean =
        accessibleName.orEmpty().contains("download", ignoreCase = true) ||
            testId.orEmpty().contains("download", ignoreCase = true)

    fun isNavigationControl(): Boolean = listOf(accessibleName, testId).any {
        it.orEmpty().matches(Regex("(?i).*\\b(gallery|images|collection|library|portfolio|photos|media|browse|view)\\b.*"))
    }

    fun isMenuControl(): Boolean = listOf(accessibleName, testId).any {
        it.orEmpty().matches(Regex("(?i).*\\b(more|menu|options|actions)\\b.*"))
    }

    fun stableShape(): List<String> = listOf(tag.lowercase(), role.lowercase()) +
        ancestors.flatMap { listOf(it.tag.lowercase(), it.role.lowercase()) }
}

enum class ObservationKind { ACTIVATE, BACK, PAGE_STATE, DOWNLOAD_COMPLETED }

/** Only coarse page-state facts are allowed. Never add URLs, titles, text, or form state here. */
data class PageState(val ready: Boolean, val dialogPresent: Boolean, val historyAvailable: Boolean, val singleImageView: Boolean = false, val menuPresent: Boolean = false) {
    /** Browser history length may increase during a full-page image view; compare visible listing state only. */
    fun matchesListing(other: PageState): Boolean =
        ready == other.ready && dialogPresent == other.dialogPresent &&
            singleImageView == other.singleImageView && menuPresent == other.menuPresent
}

data class WorkflowObservation(
    val kind: ObservationKind,
    val target: SemanticTarget? = null,
    val pageState: PageState? = null,
)

data class DownloadSample(
    val providerOrigin: String,
    val observations: List<WorkflowObservation>,
    val completed: Boolean,
)

enum class WorkflowStepKind { NAVIGATE, OPEN_MENU, SELECT_IMAGE, ACTIVATE_CONTROL, RETURN_TO_LIST, WAIT_FOR_PAGE, WAIT_FOR_DOWNLOAD, PENDING_CONTROL }

data class WorkflowStep(
    val kind: WorkflowStepKind,
    val target: SemanticTarget? = null,
    val expectedState: PageState? = null,
)

data class InferredDownloadWorkflow(
    val providerOrigin: String,
    val steps: List<WorkflowStep>,
    val sampleImageTargets: List<SemanticTarget> = emptyList(),
)

sealed interface WorkflowInference {
    data class Success(val workflow: InferredDownloadWorkflow) : WorkflowInference
    data class Rejected(val reason: String) : WorkflowInference
}

object DownloadWorkflowInference {
    const val MAX_OBSERVATIONS = 80

    /**
     * Infer only when both successful samples have the same action shape, exactly one replaceable
     * image-choice target is isolated, and one interactive control is tied to each native download.
     * The two image descriptors must be distinct but share the same semantic shape. Any ambiguity fails closed.
     */
    fun infer(first: DownloadSample, second: DownloadSample): WorkflowInference {
        if (first.providerOrigin != second.providerOrigin ||
            !first.providerOrigin.matches(Regex("^https://[A-Za-z0-9.-]+$"))
        ) return WorkflowInference.Rejected("Samples must belong to the same HTTPS provider origin.")
        if (!first.completed || !second.completed) return WorkflowInference.Rejected("Both user-performed downloads must complete.")
        if (first.observations.isEmpty() || first.observations.size != second.observations.size ||
            first.observations.size > MAX_OBSERVATIONS
        ) return WorkflowInference.Rejected("The two interaction sequences do not have a bounded matching shape.")

        val variableImageIndices = mutableListOf<Int>()
        val pendingControlIndices = mutableListOf<Int>()
        var sawDownloadControl = false
        var sawImage = false
        val steps = mutableListOf<WorkflowStep>()

        first.observations.indices.forEach { index ->
            val a = first.observations[index]
            val b = second.observations[index]
            if (a.kind != b.kind) return WorkflowInference.Rejected("The two interaction sequences differ.")
            when (a.kind) {
                ObservationKind.ACTIVATE -> {
                    val left = a.target ?: return WorkflowInference.Rejected("An interaction target is missing.")
                    val right = b.target ?: return WorkflowInference.Rejected("An interaction target is missing.")
                    if (left != right && !(left.isImageChoice() && right.isImageChoice() && left.stableShape() == right.stableShape())) {
                        return WorkflowInference.Rejected("A non-image control changed between samples.")
                    }
                    when {
                        left.isBackControl() -> steps += WorkflowStep(WorkflowStepKind.RETURN_TO_LIST, left)
                        left.isImageChoice() && right.isImageChoice() && left.stableShape() == right.stableShape() -> {
                            variableImageIndices += index
                            sawImage = true
                            steps += WorkflowStep(WorkflowStepKind.SELECT_IMAGE, left)
                        }
                        left.isDownloadControl() -> {
                            if (sawDownloadControl) return WorkflowInference.Rejected("More than one download control was observed.")
                            sawDownloadControl = true
                            steps += WorkflowStep(WorkflowStepKind.ACTIVATE_CONTROL, left)
                        }
                        left.isNavigationControl() -> {
                            if (!sawImage) return WorkflowInference.Rejected("Start learning on the image listing; navigation before image selection cannot be replayed safely.")
                            steps += WorkflowStep(WorkflowStepKind.NAVIGATE, left)
                        }
                        left.isMenuControl() -> {
                            if (!sawImage) return WorkflowInference.Rejected("Start learning on the image listing; open menus only after selecting an image.")
                            steps += WorkflowStep(WorkflowStepKind.OPEN_MENU, left)
                        }
                        else -> {
                            if (!sawImage) return WorkflowInference.Rejected("An unrecognized control changed before image selection.")
                            pendingControlIndices += steps.size
                            steps += WorkflowStep(WorkflowStepKind.PENDING_CONTROL, left)
                        }
                    }
                }
                ObservationKind.BACK -> {
                    if (a.target != b.target) {
                        return WorkflowInference.Rejected("The return control changed between learning samples.")
                    }
                    if (a.target != null && !a.target.isInteractiveControl()) {
                        return WorkflowInference.Rejected("The observed return control was not interactive.")
                    }
                    if (b.target != null && !b.target.isInteractiveControl()) {
                        return WorkflowInference.Rejected("The observed return control was not interactive.")
                    }
                    val returnTarget = a.target ?: b.target
                    val lastReturn = steps.lastOrNull()?.takeIf { it.kind == WorkflowStepKind.RETURN_TO_LIST }
                    when {
                        lastReturn == null -> steps += WorkflowStep(WorkflowStepKind.RETURN_TO_LIST, returnTarget)
                        lastReturn.target == null && returnTarget != null -> steps[steps.lastIndex] =
                            WorkflowStep(WorkflowStepKind.RETURN_TO_LIST, returnTarget)
                    }
                }
                ObservationKind.PAGE_STATE -> {
                    if (a.pageState == null || a.pageState != b.pageState) return WorkflowInference.Rejected("Page-state transitions differ.")
                    steps += WorkflowStep(WorkflowStepKind.WAIT_FOR_PAGE, expectedState = a.pageState)
                }
                ObservationKind.DOWNLOAD_COMPLETED -> {
                    if (a.target != null || b.target != null) {
                        return WorkflowInference.Rejected("Download completion cannot carry a page target.")
                    }
                    if (!sawDownloadControl) {
                        if (pendingControlIndices.size != 1) {
                            return WorkflowInference.Rejected("Could not identify one unique control that caused the native download.")
                        }
                        val candidateIndex = pendingControlIndices.single()
                        steps[candidateIndex] = steps[candidateIndex].copy(kind = WorkflowStepKind.ACTIVATE_CONTROL)
                        sawDownloadControl = true
                    } else if (pendingControlIndices.isNotEmpty()) {
                        return WorkflowInference.Rejected("An unrecognized control appeared in the download sequence.")
                    }
                    steps += WorkflowStep(WorkflowStepKind.WAIT_FOR_DOWNLOAD)
                }
            }
        }

        if (variableImageIndices.size != 1) return WorkflowInference.Rejected("Could not isolate exactly one replaceable image selection.")
        if (!sawDownloadControl) return WorkflowInference.Rejected("No user action could be tied to a native image download.")
        val completionIndices = first.observations.indices.filter { first.observations[it].kind == ObservationKind.DOWNLOAD_COMPLETED }
        val completionIndex = completionIndices.singleOrNull()
        if (completionIndex == null || first.observations.drop(completionIndex + 1).none { it.kind == ObservationKind.BACK }) {
            return WorkflowInference.Rejected("Each sample must include verified download completion and the return from the image-focused view.")
        }
        val imageStepIndex = steps.indexOfFirst { it.kind == WorkflowStepKind.SELECT_IMAGE }
        val initialStateIndex = steps.indexOfFirst { it.kind == WorkflowStepKind.WAIT_FOR_PAGE }
        val downloadStepIndex = steps.indexOfFirst { it.kind == WorkflowStepKind.ACTIVATE_CONTROL }
        val firstActionAfterImage = (imageStepIndex + 1 until downloadStepIndex)
            .firstOrNull { steps[it].kind != WorkflowStepKind.WAIT_FOR_PAGE } ?: downloadStepIndex
        val focusedStateIndex = (imageStepIndex + 1 until firstActionAfterImage)
            .lastOrNull { steps[it].kind == WorkflowStepKind.WAIT_FOR_PAGE } ?: -1
        if (initialStateIndex < 0 || focusedStateIndex < 0 || initialStateIndex > imageStepIndex) {
            return WorkflowInference.Rejected("The image-list and image-focused page states could not be distinguished.")
        }
        if (steps.count { it.kind == WorkflowStepKind.ACTIVATE_CONTROL } != 1 ||
            steps.indexOfFirst { it.kind == WorkflowStepKind.ACTIVATE_CONTROL } < imageStepIndex
        ) return WorkflowInference.Rejected("The workflow must have exactly one native download control after image selection.")
        val sampleImageTargets = listOf(
            first.observations[variableImageIndices.single()].target!!,
            second.observations[variableImageIndices.single()].target!!,
        ).distinct()
        if (sampleImageTargets.size != 2) {
            return WorkflowInference.Rejected("The two sample images did not have distinct semantic locators. Choose two distinguishable images.")
        }
        return WorkflowInference.Success(InferredDownloadWorkflow(first.providerOrigin, steps, sampleImageTargets))
    }
}

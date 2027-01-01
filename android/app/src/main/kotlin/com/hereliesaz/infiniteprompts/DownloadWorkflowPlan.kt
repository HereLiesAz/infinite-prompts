package com.hereliesaz.infiniteprompts

/** Validated, typed execution plan derived only from two matching native-download samples. */
data class DownloadExecutionPlan(
    val initialState: PageState,
    val focusedState: PageState,
    val beforeImage: List<WorkflowStep>,
    val beforeDownload: List<WorkflowStep>,
    val downloadTarget: SemanticTarget,
    val returnTarget: SemanticTarget?,
)

sealed interface DownloadPlanResult {
    data class Success(val plan: DownloadExecutionPlan) : DownloadPlanResult
    data class Rejected(val reason: String) : DownloadPlanResult
}

object DownloadWorkflowPlanner {
    fun create(workflow: InferredDownloadWorkflow): DownloadPlanResult {
        val steps = workflow.steps
        val imageIndices = steps.indices.filter { steps[it].kind == WorkflowStepKind.SELECT_IMAGE }
        val imageIndex = imageIndices.singleOrNull()
            ?: return DownloadPlanResult.Rejected("The inferred workflow must contain exactly one replaceable image action.")
        val downloadIndices = steps.indices.filter { steps[it].kind == WorkflowStepKind.ACTIVATE_CONTROL }
        val waitDownloadIndices = steps.indices.filter { steps[it].kind == WorkflowStepKind.WAIT_FOR_DOWNLOAD }
        val returnIndices = steps.indices.filter { steps[it].kind == WorkflowStepKind.RETURN_TO_LIST }
        if (imageIndex < 0 || downloadIndices.size != 1 || waitDownloadIndices.size != 1 || returnIndices.size != 1) {
            return DownloadPlanResult.Rejected("The inferred workflow does not have one image, download and return action.")
        }
        val downloadIndex = downloadIndices.single()
        val waitDownloadIndex = waitDownloadIndices.single()
        val returnIndex = returnIndices.single()
        if (imageIndex >= downloadIndex || downloadIndex >= waitDownloadIndex || waitDownloadIndex >= returnIndex) {
            return DownloadPlanResult.Rejected("The inferred workflow actions are out of order.")
        }
        val initialStateIndex = steps.indices.firstOrNull {
            it < imageIndex && steps[it].kind == WorkflowStepKind.WAIT_FOR_PAGE
        } ?: return DownloadPlanResult.Rejected("The image-list state was not captured.")
        val firstActionAfterImage = (imageIndex + 1 until downloadIndex)
            .firstOrNull { steps[it].kind != WorkflowStepKind.WAIT_FOR_PAGE } ?: downloadIndex
        val focusedStateIndex = (imageIndex + 1 until firstActionAfterImage)
            .lastOrNull { steps[it].kind == WorkflowStepKind.WAIT_FOR_PAGE }
            ?: return DownloadPlanResult.Rejected("The focused-image state was not captured.")
        val initialState = steps[initialStateIndex].expectedState
            ?: return DownloadPlanResult.Rejected("The image-list state is incomplete.")
        val focusedState = steps[focusedStateIndex].expectedState
            ?: return DownloadPlanResult.Rejected("The focused-image state is incomplete.")
        if (initialState == focusedState) {
            return DownloadPlanResult.Rejected("The listing and focused-image states are indistinguishable.")
        }
        val downloadTarget = steps[downloadIndex].target
            ?: return DownloadPlanResult.Rejected("The native download control has no semantic target.")
        if (!downloadTarget.isInteractiveControl()) {
            return DownloadPlanResult.Rejected("The native download target is not an interactive control.")
        }
        val returnTarget = steps[returnIndex].target
        if (returnTarget != null && !returnTarget.isInteractiveControl()) {
            return DownloadPlanResult.Rejected("The return target is not a verified interactive control.")
        }
        if (returnTarget == null && !focusedState.historyAvailable) {
            return DownloadPlanResult.Rejected("The focused-image view has no verified browser-history return path.")
        }
        if (steps.any { it.kind == WorkflowStepKind.PENDING_CONTROL }) {
            return DownloadPlanResult.Rejected("The workflow still contains an unclassified control.")
        }
        val beforeImage = steps.subList(initialStateIndex + 1, imageIndex)
        if (beforeImage.isNotEmpty()) {
            return DownloadPlanResult.Rejected("Start the workflow on the image listing; no pre-image navigation is replayed.")
        }
        val beforeDownload = steps.subList(focusedStateIndex + 1, downloadIndex)
        val allowedPreparatory = setOf(WorkflowStepKind.NAVIGATE, WorkflowStepKind.OPEN_MENU, WorkflowStepKind.WAIT_FOR_PAGE)
        if (beforeImage.any { it.kind !in allowedPreparatory } || beforeDownload.any { it.kind !in allowedPreparatory }) {
            return DownloadPlanResult.Rejected("The workflow contains an unsupported action before the download.")
        }
        for (actions in listOf(beforeImage, beforeDownload)) {
            if (actions.indices.any { index ->
                    actions[index].kind in setOf(WorkflowStepKind.NAVIGATE, WorkflowStepKind.OPEN_MENU) &&
                        actions.getOrNull(index + 1)?.kind != WorkflowStepKind.WAIT_FOR_PAGE
                }
            ) return DownloadPlanResult.Rejected("Every navigation or menu action must have an immediate page-state check.")
        }
        return DownloadPlanResult.Success(
            DownloadExecutionPlan(
                initialState,
                focusedState,
                beforeImage,
                beforeDownload,
                downloadTarget,
                returnTarget,
            ),
        )
    }
}

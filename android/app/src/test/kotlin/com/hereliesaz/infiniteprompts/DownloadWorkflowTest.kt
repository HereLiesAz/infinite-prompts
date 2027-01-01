package com.hereliesaz.infiniteprompts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadWorkflowTest {
    private val origin = "https://www.example.com"

    private fun sample(alt: String, completed: Boolean = true) = DownloadSample(
        providerOrigin = origin,
        completed = completed,
        observations = listOf(
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, false, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("a", "link", null, null, alt, true)),
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, true, true, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Download image", null, null, false)),
            WorkflowObservation(ObservationKind.DOWNLOAD_COMPLETED),
            WorkflowObservation(ObservationKind.BACK),
        ),
    )

    @Test fun infersOneReplaceableImageAndStableNativeDownloadFlow() {
        val result = DownloadWorkflowInference.infer(sample("first.png"), sample("second.png"))
        assertTrue(result is WorkflowInference.Success)
        val workflow = (result as WorkflowInference.Success).workflow
        assertEquals(origin, workflow.providerOrigin)
        assertEquals(WorkflowStepKind.SELECT_IMAGE, workflow.steps[1].kind)
        assertEquals(WorkflowStepKind.ACTIVATE_CONTROL, workflow.steps[3].kind)
        assertEquals(WorkflowStepKind.WAIT_FOR_DOWNLOAD, workflow.steps[4].kind)
        assertEquals(WorkflowStepKind.RETURN_TO_LIST, workflow.steps.last().kind)
    }

    @Test fun rejectsDifferentProviderOrigins() {
        val result = DownloadWorkflowInference.infer(sample("a.png"), sample("b.png").copy(providerOrigin = "https://other.example"))
        assertTrue(result is WorkflowInference.Rejected)
    }

    @Test fun rejectsUnverifiedDownloads() {
        val result = DownloadWorkflowInference.infer(sample("a.png"), sample("b.png", completed = false))
        assertTrue(result is WorkflowInference.Rejected)
    }

    @Test fun rejectsChangingNonImageControl() {
        val second = sample("b.png").copy(observations = sample("b.png").observations.toMutableList().also {
            it[3] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Other", null, null, false))
        })
        assertTrue(DownloadWorkflowInference.infer(sample("a.png"), second) is WorkflowInference.Rejected)
    }

    @Test fun rejectsAmbiguousImageSelections() {
        fun twoImages(firstAlt: String, secondAlt: String) = sample(firstAlt).copy(observations = listOf(
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, false, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("img", "img", null, null, firstAlt, true)),
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, true, true, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("img", "img", null, null, secondAlt, true)),
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, true, true, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Download image", null, null, false)),
            WorkflowObservation(ObservationKind.DOWNLOAD_COMPLETED),
            WorkflowObservation(ObservationKind.BACK),
        ))
        assertTrue(DownloadWorkflowInference.infer(twoImages("a1", "a2"), twoImages("b1", "b2")) is WorkflowInference.Rejected)
    }

    @Test fun rejectsSamplesWithMultipleUnclassifiedControlsBeforeDownload() {
        fun ambiguous(alt: String) = sample(alt).copy(observations = sample(alt).observations.toMutableList().also {
            it[3] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Save", null, null, false))
            it.add(4, WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Continue", null, null, false)))
        })
        assertTrue(DownloadWorkflowInference.infer(ambiguous("a.png"), ambiguous("b.png")) is WorkflowInference.Rejected)
    }

    @Test fun boundsObservationCount() {
        val many = sample("a.png").copy(observations = List(81) { WorkflowObservation(ObservationKind.BACK) })
        assertTrue(DownloadWorkflowInference.infer(many, many) is WorkflowInference.Rejected)
    }

    @Test fun rejectsNonHttpsOrCredentialBearingOrigin() {
        val unsafe = sample("a.png").copy(providerOrigin = "https://user:secret@example.com")
        assertTrue(DownloadWorkflowInference.infer(unsafe, unsafe) is WorkflowInference.Rejected)
    }
    @Test fun acceptsDistinctImageDescriptorsWithTheSameSemanticShape() {
        val first = sample("image thumbnail one")
        val second = sample("image thumbnail two")
        assertTrue(DownloadWorkflowInference.infer(first, second) is WorkflowInference.Success)
    }

    @Test fun rejectsDifferentPageStateTransitions() {
        val second = sample("b.png").copy(observations = sample("b.png").observations.toMutableList().also {
            it[2] = WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, true, true, false))
        })
        assertTrue(DownloadWorkflowInference.infer(sample("a.png"), second) is WorkflowInference.Rejected)
    }

    @Test fun rejectsACompletedDownloadWithoutReturningFromTheFocusedView() {
        val first = sample("a.png").copy(observations = sample("a.png").observations.dropLast(1))
        val second = sample("b.png").copy(observations = sample("b.png").observations.dropLast(1))
        assertTrue(DownloadWorkflowInference.infer(first, second) is WorkflowInference.Rejected)
    }
    @Test fun mapsARecordedCloseControlToOneReturnStep() {
        val first = sample("a.png").copy(observations = sample("a.png").observations.toMutableList().also {
            it[it.lastIndex] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Close image", null, null, false))
            it.add(WorkflowObservation(ObservationKind.BACK))
        })
        val second = sample("b.png").copy(observations = sample("b.png").observations.toMutableList().also {
            it[it.lastIndex] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Close image", null, null, false))
            it.add(WorkflowObservation(ObservationKind.BACK))
        })
        val result = DownloadWorkflowInference.infer(first, second) as WorkflowInference.Success
        assertEquals(1, result.workflow.steps.count { it.kind == WorkflowStepKind.RETURN_TO_LIST })
    }

    @Test fun doesNotTreatFeedbackAsABackControl() {
        val target = SemanticTarget("button", "button", "Feedback", null, null, false)
        assertTrue(!target.isBackControl())
    }
    @Test fun semanticTargetShapeIncludesBoundedAncestorRolesWithoutCoordinates() {
        val target = SemanticTarget(
            "img", "img", "A study", "image-card", "A study", true,
            listOf(SemanticAnchor("article", "article", null, "gallery-card")),
        )
        assertEquals(listOf("img", "img", "article", "article"), target.stableShape())
        assertTrue(target.isImageChoice())
        assertTrue(!target.isDownloadControl())
    }

    @Test fun semanticControlClassificationDoesNotTreatFeedbackAsReturnOrDownload() {
        val feedback = SemanticTarget("button", "button", "Feedback", null, null, false)
        val download = SemanticTarget("button", "button", "Download image", null, null, false)
        val close = SemanticTarget("button", "button", "Close image", null, null, false)
        val iconButton = SemanticTarget("button", "button", "Options", null, null, true)
        val linkedImage = SemanticTarget("a", "link", null, null, "preview", true)
        assertTrue(!iconButton.isImageChoice())
        assertTrue(iconButton.isInteractiveControl())
        assertTrue(linkedImage.isImageChoice())
        assertTrue(linkedImage.isInteractiveControl())
        assertTrue(!feedback.isBackControl())
        assertTrue(!feedback.isDownloadControl())
        assertTrue(download.isDownloadControl())
        assertTrue(close.isBackControl())
    }

    @Test fun tiesAnUnlabeledUniqueControlToTheNativeDownloadEvent() {
        val first = sample("first").copy(observations = sample("first").observations.toMutableList().also {
            it[3] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", null, null, null, false))
        })
        val second = sample("second").copy(observations = sample("second").observations.toMutableList().also {
            it[3] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", null, null, null, false))
        })
        val result = DownloadWorkflowInference.infer(first, second) as WorkflowInference.Success
        assertEquals(WorkflowStepKind.ACTIVATE_CONTROL, result.workflow.steps[3].kind)
    }

    @Test fun rejectsUnrecognizedControlBeforeImageSelection() {
        val first = sample("first").copy(observations = sample("first").observations.toMutableList().also {
            it[1] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Delete account", null, null, false))
        })
        val second = sample("second").copy(observations = sample("second").observations.toMutableList().also {
            it[1] = WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Delete account", null, null, false))
        })
        assertTrue(DownloadWorkflowInference.infer(first, second) is WorkflowInference.Rejected)
    }

    @Test fun plannerExtractsInitialFocusedAndReturnStatesFromTheInferredSequence() {
        val workflow = (DownloadWorkflowInference.infer(sample("first"), sample("second")) as WorkflowInference.Success).workflow
        val result = DownloadWorkflowPlanner.create(workflow) as DownloadPlanResult.Success
        assertEquals(PageState(true, false, true), result.plan.initialState)
        assertEquals(PageState(true, true, true, true), result.plan.focusedState)
        assertTrue(result.plan.beforeImage.isEmpty())
        assertEquals("Download image", result.plan.downloadTarget.accessibleName)
        assertEquals(null, result.plan.returnTarget)
    }

    @Test fun plannerRejectsMissingOrOutOfOrderExecutionSteps() {
        val workflow = (DownloadWorkflowInference.infer(sample("first"), sample("second")) as WorkflowInference.Success).workflow
        val missing = workflow.copy(steps = workflow.steps.filterNot { it.kind == WorkflowStepKind.WAIT_FOR_DOWNLOAD })
        assertTrue(DownloadWorkflowPlanner.create(missing) is DownloadPlanResult.Rejected)
        val reordered = workflow.copy(steps = workflow.steps.reversed())
        assertTrue(DownloadWorkflowPlanner.create(reordered) is DownloadPlanResult.Rejected)
    }

    @Test fun plannerRejectsPageStatesThatCannotDistinguishTheFocusedImage() {
        val workflow = (DownloadWorkflowInference.infer(sample("first"), sample("second")) as WorkflowInference.Success).workflow
        val statesCollapsed = workflow.copy(steps = workflow.steps.map {
            if (it.kind == WorkflowStepKind.WAIT_FOR_PAGE) it.copy(expectedState = PageState(true, false, true, false)) else it
        })
        assertTrue(DownloadWorkflowPlanner.create(statesCollapsed) is DownloadPlanResult.Rejected)
    }

    @Test fun retainsBothLearningImagesSoTheyCannotBeReusedForCalibrationOrBatch() {
        val workflow = (DownloadWorkflowInference.infer(sample("first.png"), sample("second.png")) as WorkflowInference.Success).workflow
        assertEquals(2, workflow.sampleImageTargets.size)
        assertTrue(workflow.sampleImageTargets.any { it.imageAlt == "first.png" })
        assertTrue(workflow.sampleImageTargets.any { it.imageAlt == "second.png" })
    }

    @Test fun rejectsLearningThatStartsBeforeTheImageListing() {
        fun withGallery(alt: String) = sample(alt).copy(observations = sample(alt).observations.toMutableList().also {
            it.add(1, WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Gallery", null, null, false)))
            it.add(2, WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, false, true)))
        })
        assertTrue(DownloadWorkflowInference.infer(withGallery("first"), withGallery("second")) is WorkflowInference.Rejected)
    }

    @Test fun plannerSeparatesFocusedImageStateFromARequiredDownloadMenu() {
        fun withMenu(alt: String) = sample(alt).copy(observations = listOf(
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, false, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("a", "link", null, null, alt, true)),
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, true, true, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "More options", null, null, false)),
            WorkflowObservation(ObservationKind.PAGE_STATE, pageState = PageState(true, true, true, true, true)),
            WorkflowObservation(ObservationKind.ACTIVATE, SemanticTarget("button", "button", "Save image", null, null, false)),
            WorkflowObservation(ObservationKind.DOWNLOAD_COMPLETED),
            WorkflowObservation(ObservationKind.BACK),
        ))
        val workflow = (DownloadWorkflowInference.infer(withMenu("first"), withMenu("second")) as WorkflowInference.Success).workflow
        val plan = (DownloadWorkflowPlanner.create(workflow) as DownloadPlanResult.Success).plan
        assertEquals(WorkflowStepKind.OPEN_MENU, plan.beforeDownload.first().kind)
        assertEquals(PageState(true, true, true, true), plan.focusedState)
        assertTrue(plan.beforeDownload.last().expectedState?.menuPresent == true)
    }

    @Test fun rejectsTwoSamplesWithTheSameImageLocator() {
        assertTrue(DownloadWorkflowInference.infer(sample("same.png"), sample("same.png")) is WorkflowInference.Rejected)
    }

    @Test fun acceptsAnUnlabeledCloseOnlyWhenTheListingReturnWasConfirmed() {
        fun withUnlabeledClose(alt: String) = sample(alt).copy(observations = sample(alt).observations.toMutableList().also {
            it[it.lastIndex] = WorkflowObservation(
                ObservationKind.BACK,
                SemanticTarget("button", "button", null, null, null, false),
            )
        })
        val workflow = (DownloadWorkflowInference.infer(withUnlabeledClose("first"), withUnlabeledClose("second")) as WorkflowInference.Success).workflow
        val plan = (DownloadWorkflowPlanner.create(workflow) as DownloadPlanResult.Success).plan
        assertEquals("button", plan.returnTarget?.tag)
    }

    @Test fun listingStateComparisonIgnoresHistoryLengthButKeepsVisibleState() {
        assertTrue(PageState(true, false, false).matchesListing(PageState(true, false, true)))
        assertTrue(!PageState(true, false, false).matchesListing(PageState(true, true, true)))
    }

    @Test fun rejectsReturnControlsThatDifferBetweenSamples() {
        val first = sample("first").copy(observations = sample("first").observations.toMutableList().also {
            it[it.lastIndex] = WorkflowObservation(ObservationKind.BACK, SemanticTarget("button", "button", "Close image", null, null, false))
        })
        val second = sample("second").copy(observations = sample("second").observations.toMutableList().also {
            it[it.lastIndex] = WorkflowObservation(ObservationKind.BACK, SemanticTarget("button", "button", "Back to gallery", null, null, false))
        })
        assertTrue(DownloadWorkflowInference.infer(first, second) is WorkflowInference.Rejected)
    }

    @Test fun downloadIconButtonsAreNotMistakenForImageTargets() {
        val iconButton = SemanticTarget("button", "button", "Download", null, null, true)
        val imageLink = SemanticTarget("a", "a", null, null, null, true)
        assertTrue(!iconButton.isImageChoice())
        assertTrue(imageLink.isImageChoice())
    }

}

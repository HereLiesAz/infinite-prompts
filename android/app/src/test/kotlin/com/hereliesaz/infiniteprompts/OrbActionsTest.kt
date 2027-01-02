package com.hereliesaz.infiniteprompts

import com.hereliesaz.conveyance.Act
import com.hereliesaz.conveyance.ActEmphasis
import com.hereliesaz.conveyance.ActState
import com.hereliesaz.conveyance.ElementId
import com.hereliesaz.conveyance.Gate
import com.hereliesaz.conveyance.Outcome
import com.hereliesaz.conveyance.SubjectId
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Offset
import compose.conveyance.ConveyWeight
import compose.conveyance.orb.OrbBounds
import compose.conveyance.orb.OrbState
import compose.conveyance.toConveyGate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbActionsTest {
    private fun ctx(
        open: Boolean = true, blank: Boolean = false, confirm: Boolean = false, auth: Boolean = false, sending: Boolean = false, places: Boolean = false,
        back: Boolean = false, premise: Boolean = false, mode: String = "pattern", installed: Boolean = false, loaded: Boolean = false, busy: Boolean = false,
        unlinked: Boolean = false, dispatch: Boolean = false, download: Boolean = false, running: Boolean = false, blind: Boolean = false, key: Boolean = false,
        provider: String = "midjourney",
    ) = OrbContext(open, blank, confirm, auth, sending, places, back, provider, premise, false, null, mode, "any", installed, loaded, busy, unlinked, dispatch, download, running, blind, key)
        .copy(supportsDownloadAutomation = true)

    private fun acts(c: OrbContext) = orbActions(c).map { it.action }
    private fun gen(c: OrbContext) = generationActions(c).map { it.action }

    @Test fun recipeScreenDoesNotOfferSend() {
        val c = ctx(auth = true, premise = true).copy(dialogOpen = true, editingRecipe = true)
        assertEquals(listOf(OrbAction.Prompt), acts(c))
    }

    @Test fun workflowIconStatePrioritizesTheMostSpecificActiveTask() {
        assertEquals("app", orbWorkflowIconKey(imageReviewActive = false, feedbackReviewActive = false, dialogOpen = false))
        assertEquals("premise-editor", orbWorkflowIconKey(imageReviewActive = false, feedbackReviewActive = false, dialogOpen = true))
        assertEquals("feedback-review", orbWorkflowIconKey(imageReviewActive = false, feedbackReviewActive = true, dialogOpen = true))
        assertEquals("image-review", orbWorkflowIconKey(imageReviewActive = true, feedbackReviewActive = true, dialogOpen = true))
    }

    @Test fun theOrbWearsWhatItIsOverOnlyWhereADropWouldWork() {
        fun key(hover: HoverKind, authorized: Boolean = false, confirm: Boolean = false, dialog: Boolean = false) =
            orbWorkflowIconKey(false, false, dialog, hover, authorized, confirm)
        assertEquals("text-target", key(HoverKind.TEXT, confirm = true))
        assertEquals("text-target", key(HoverKind.TEXT, authorized = true))
        assertEquals("app", key(HoverKind.TEXT))
        assertEquals("image-target", key(HoverKind.IMAGE, authorized = true))
        assertEquals("app", key(HoverKind.IMAGE, confirm = true))
        assertEquals("app", key(HoverKind.NONE, authorized = true))
        assertEquals("premise-editor", key(HoverKind.TEXT, authorized = true, dialog = true))
    }

    @Test fun orbSaverRestoresTheDroppedPosition() {
        val orb = OrbState()
        val bounds = OrbBounds(widthPx = 500f, heightPx = 800f, orbPx = 56f, marginPx = 16f, bottomClearancePx = 0f)
        orb.dragBy(Offset(120f, -80f), bounds)
        val expected = orb.dropPoint
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saved = with(OrbState.Saver) { scope.save(orb) }
        val restored = saved?.let { OrbState.Saver.restore(it) }
        assertEquals(expected, restored?.dropPoint)
    }

    @Test fun generateHeroLongPressOffersPreviewWithoutChangingTheNormalSendAction() {
        val hero = OrbEntry(OrbAction.Generate).toButton()
        val preview = requireNotNull(hero.longPress)
        assertEquals(OrbAction.Generate, OrbEntry.of(hero).action)
        assertEquals(OrbAction.NewPrompt, OrbEntry.of(preview).action)
        assertEquals("Generate a premise only", preview.label)
        assertEquals(ConveyWeight.Primary, preview.weight)
    }

    @Test fun customSiteIconsHaveStableIdentityAcrossRecomposition() {
        val entry = OrbEntry(OrbAction.SwitchProvider, "provider-id", "Switch provider")
        assertEquals(entry.toButton().icon, entry.toButton().icon)
    }

    @Test fun sendActBlocksUntilTheComposerGateIsSatisfiedAndKeepsItsEscortAddress() = runBlocking {
        val composer = ElementId("provider.composer")
        val providerPage = ElementId("provider.page")
        var confirmed = false
        var sent = false
        val gate = Gate("provider.confirmed", providerPage) { confirmed }
        val act = Act.send(
            id = "prompt.send-current",
            subject = SubjectId("current-prompt"),
            to = composer,
            requires = listOf(gate),
            emphasis = ActEmphasis.Heroic,
            perform = { sent = true; Outcome.Done },
        )
        val conveyedGate = gate.toConveyGate()
        assertEquals("provider.page", conveyedGate.identity)
        assertFalse(conveyedGate.isSatisfied())
        assertTrue(act.engage() is ActState.Blocked)
        assertFalse(sent)
        confirmed = true
        assertTrue(conveyedGate.isSatisfied())
        assertEquals(ActState.Settled, act.engage())
        assertTrue(sent)
    }

    @Test fun noProviderOffersOpenFirst() = assertEquals(listOf(OrbAction.OpenProvider, OrbAction.Places), acts(ctx(open = false)))
    @Test fun blankPageOffersRetryFirst() = assertEquals(OrbAction.Retry, acts(ctx(blank = true)).first())
    @Test fun signedOutOffersTheConfirmOnceItCanBePressed() {
        assertEquals(OrbAction.SignedIn, acts(ctx(confirm = true)).first())
        assertTrue(OrbAction.SignedIn !in acts(ctx(confirm = false)))
    }
    @Test fun unlockedOffersGenerateThenThePrompt() {
        assertEquals(listOf(OrbAction.Generate, OrbAction.Prompt, OrbAction.Reload, OrbAction.LearnDownloader, OrbAction.DesktopView, OrbAction.Places), acts(ctx(auth = true)))
    }
    @Test fun downloaderLearningAndDesktopModeAreExplicitProviderActions() {
        val normal = orbActions(ctx(auth = true))
        assertEquals("Learn this site's downloader", normal.single { it.action == OrbAction.LearnDownloader }.label)
        assertEquals("Switch to desktop view", normal.single { it.action == OrbAction.DesktopView }.label)
        val desktop = orbActions(ctx(auth = true).copy(desktopMode = true))
        assertEquals("Switch to mobile view", desktop.single { it.action == OrbAction.DesktopView }.label)
        assertEquals(listOf(OrbAction.CancelLearning), acts(ctx(auth = true).copy(learningDownloader = true)))
    }

    @Test fun backIsHiddenUntilThereIsSomewhereToGo() {
        assertFalse(OrbAction.Back in acts(ctx(auth = true)))
        assertTrue(OrbAction.Back in acts(ctx(auth = true, back = true)))
    }
    @Test fun sendingYieldsInPlaceAndNothingElseSpawns() = assertEquals(listOf(OrbAction.Sending), acts(ctx(auth = true, sending = true)))
    @Test fun theFavoritesAreEveryProviderButTheOpenOne() {
        val entries = orbActions(ctx(places = true, provider = "midjourney")).filter { it.action == OrbAction.SwitchProvider }
        assertEquals(Providers.all.keys - "midjourney", entries.map { it.arg }.toSet())
    }
    @Test fun unusableThingsAreHidden() {
        val none = acts(ctx(places = true)) + generationActions(ctx(auth = false)).map { it.action }
        for (a in listOf(OrbAction.Keep, OrbAction.Like, OrbAction.Dislike, OrbAction.ChangeSource, OrbAction.LinkDownload, OrbAction.RemoveDownload, OrbAction.RunStudy, OrbAction.ExportBlind, OrbAction.ExportKey))
            assertFalse("$a must be hidden", a in none)
        // A link needs both a download without a prompt and a prompt that was sent.
        assertFalse(OrbAction.LinkDownload in gen(ctx(unlinked = true)))
        assertTrue(OrbAction.LinkDownload in gen(ctx(unlinked = true, dispatch = true)))
        // Reachable from the default mode: the other sources only appear once a model is loaded.
        assertTrue(OrbAction.InstallModel in gen(ctx()))
        assertTrue(OrbAction.LoadModel in gen(ctx(installed = true)))
        assertFalse(OrbAction.LoadModel in gen(ctx(installed = true, loaded = true)))
        assertTrue(OrbAction.InstallModel in gen(ctx(mode = "lfm")))
        assertTrue(OrbAction.LoadModel in gen(ctx(mode = "lfm", installed = true)))
        assertFalse(OrbAction.InstallModel in gen(ctx(mode = "lfm", busy = true)))
        assertFalse(OrbAction.RunStudy in gen(ctx(auth = false, loaded = true)))
        assertTrue(OrbAction.RunStudy in gen(ctx(auth = true, loaded = true)))
        assertFalse(OrbAction.RunStudy in gen(ctx(auth = true, loaded = true, running = true)))
        assertTrue(OrbAction.ExportKey in gen(ctx(key = true)))
    }
    @Test fun savedPagesAndTheSaveButtonFollowTheFavorites() {
        val c = ctx(places = true).copy(bookmarks = listOf("https://example.com/art"))
        val e = orbActions(c)
        assertEquals(OrbAction.ChooseDownloadFolder, e.last().action)
        assertTrue(e.indexOfLast { it.action == OrbAction.SaveBookmark } < e.lastIndex)
        assertEquals("https://example.com/art", e.single { it.action == OrbAction.OpenBookmark }.arg)
        assertTrue(e.indexOfFirst { it.action == OrbAction.OpenBookmark } > e.indexOfLast { it.action == OrbAction.SwitchProvider })
        // Nothing to bookmark without a page open.
        assertFalse(OrbAction.SaveBookmark in acts(ctx(open = false, places = true)))
    }
    @Test fun openingThePremiseEditorImmediatelyMakesSendCurrentTheHero() {
        // Editor state is keyed to the open dialog, not an asynchronous text-field focus callback.
        val entries = orbActions(ctx(auth = true, premise = true).copy(dialogOpen = true))
        assertEquals(listOf(OrbAction.SendCurrent, OrbAction.NewPrompt), entries.take(2).map { it.action })
        assertEquals("Send prompt", entries.first().label)
        assertEquals(ConveyWeight.Heroic, entries.first().action.weight)
        assertEquals("Send prompt", entries.first().toButton().caption)
        assertEquals(ConveyWeight.Secondary, entries[1].action.weight)
        assertFalse(OrbAction.Generate in entries.map { it.action })
        for (nav in listOf(OrbAction.Back, OrbAction.Reload, OrbAction.Places, OrbAction.OpenProvider))
            assertFalse(nav in entries.map { it.action })

        // Keep the edited premise visible after dispatch; while a send is in flight expose progress only.
        assertEquals(
            listOf(OrbAction.Sending),
            acts(ctx(auth = true, premise = true, sending = true).copy(dialogOpen = true)),
        )
    }
    @Test fun theHeroIsCaptionedInWordsAndNothingElseIs() {
        assertEquals("I'm signed in", OrbEntry(OrbAction.SignedIn).toButton().caption)
        assertEquals(null, OrbEntry(OrbAction.Reload).toButton().caption)
    }
    @Test fun thereIsNoCloseButtonOnTheOrb() {
        for (a in OrbAction.values()) assertFalse(a.name == "CloseBrowser")
    }
    @Test fun sourceCyclesOnlyThroughWhatIsUsable() {
        assertEquals("pattern", nextSource("pattern", modelLoaded = false))
        assertEquals("lfm", nextSource("pattern", modelLoaded = true))
        assertEquals("pattern", nextSource("adaptive", modelLoaded = true))
    }
    @Test fun entriesRoundTripThroughTheirButtons() {
        val e = OrbEntry(OrbAction.SwitchProvider, "chatgpt", "Switch to ChatGPT")
        assertEquals(e, OrbEntry.of(e.toButton()))
    }
    @Test fun everyOfferHasAtMostOneHeroic() {
        for (open in listOf(true, false)) for (blank in listOf(true, false)) for (confirm in listOf(true, false)) for (auth in listOf(true, false)) for (sending in listOf(true, false)) for (places in listOf(true, false))
            assertTrue(orbActions(ctx(open, blank, confirm, auth, sending, places)).count { it.action.weight == ConveyWeight.Heroic } <= 1)
    }
    @Test fun chunkEntryCannotExposeGenerationOrSend() {
        val entries = orbActions(ctx(auth = true, premise = true).copy(dialogOpen = true, addingChunk = true))
        assertEquals(listOf(OrbAction.Prompt), entries.map { it.action })
        assertEquals("Return to premise", entries.single().label)
    }
    @Test fun savedFeedbackCanBeReviewedWhileLockedButCannotExposeGeneration() {
        val locked = ctx().copy(hasFeedback = true)
        assertTrue(OrbAction.ReviewFeedback in acts(locked))
        assertEquals(listOf(OrbAction.ReviewFeedback), acts(locked.copy(dialogOpen = true, reviewingFeedback = true)))
        val unlocked = ctx(auth = true, premise = true).copy(dialogOpen = true, reviewingFeedback = true)
        assertEquals(listOf(OrbAction.ReviewFeedback), acts(unlocked))
        assertTrue(OrbAction.ReviewFeedback in gen(ctx(auth = true, premise = true)))
    }
    @Test fun imageReviewHasOnlyReviewActionsAndNeverSend() {
        val image = ctx(auth = true, premise = true).copy(reviewingImage = true, imageVote = 1)
        assertEquals(listOf(OrbAction.LikeImage, OrbAction.DislikeImage, OrbAction.LinkImage, OrbAction.CloseImageReview), acts(image))
        assertFalse(OrbAction.LikeImage in acts(image.copy(authorized = false)))
        assertFalse(OrbAction.LikeImage in acts(image.copy(sending = true)))
    }
    @Test fun downloaderOrbActionsFollowCalibrationSelectionAndBatchState() {
        val base = ctx(auth = true)
        assertEquals(
            listOf(OrbAction.CancelLearning),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.CALIBRATING)),
        )
        assertEquals(
            listOf(OrbAction.ValidateDownloader, OrbAction.CancelLearning),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.CALIBRATING, hasCalibrationTarget = true)),
        )
        assertEquals(
            listOf(OrbAction.SelectBatchImages, OrbAction.CancelLearning),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.READY)),
        )
        assertEquals(
            listOf(OrbAction.CancelBatchSelection),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.SELECTING_BATCH)),
        )
        assertEquals(
            listOf(OrbAction.RunBatch, OrbAction.ClearBatchSelection, OrbAction.CancelBatchSelection),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.SELECTING_BATCH, selectedBatchImages = 3)),
        )
        assertEquals(
            listOf(OrbAction.CancelBatch),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.RUNNING_BATCH)),
        )
        assertEquals(
            listOf(OrbAction.RetryBatchItem, OrbAction.SkipBatchItem, OrbAction.CancelBatch),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.FAILED, failedBatchItem = true)),
        )
        assertEquals(
            listOf(OrbAction.SelectBatchImages, OrbAction.CancelLearning),
            acts(base.copy(downloadPhase = DownloadLearningStatus.Phase.COMPLETE)),
        )
    }

    @Test fun downloaderLearningIsHiddenOnHostsWithoutTheAutomationPort() {
        val actions = acts(ctx(auth = true).copy(supportsDownloadAutomation = false))
        assertTrue(OrbAction.LearnDownloader !in actions)
    }

}

package com.hereliesaz.infiniteprompts

import compose.conveyance.ConveyWeight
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

    private fun acts(c: OrbContext) = orbActions(c).map { it.action }

    @Test fun noProviderOffersOpenFirst() = assertEquals(listOf(OrbAction.OpenProvider, OrbAction.Places), acts(ctx(open = false)))
    @Test fun blankPageOffersRetryFirst() = assertEquals(OrbAction.Retry, acts(ctx(blank = true)).first())
    @Test fun signedOutOffersTheConfirmOnceItCanBePressed() {
        assertEquals(OrbAction.SignedIn, acts(ctx(confirm = true)).first())
        assertTrue(OrbAction.SignedIn !in acts(ctx(confirm = false)))
    }
    @Test fun unlockedOffersGenerateThenThePromptAndHidesSendCurrentWithoutAPremise() {
        assertEquals(listOf(OrbAction.Generate, OrbAction.Prompt, OrbAction.Reload, OrbAction.Places, OrbAction.CloseBrowser), acts(ctx(auth = true)))
        assertEquals(OrbAction.SendCurrent, acts(ctx(auth = true, premise = true))[2])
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
        val none = acts(ctx(places = true))
        for (a in listOf(OrbAction.Keep, OrbAction.Like, OrbAction.Dislike, OrbAction.ChangeSource, OrbAction.InstallModel, OrbAction.LoadModel, OrbAction.LinkDownload, OrbAction.RemoveDownload, OrbAction.RunStudy, OrbAction.ExportBlind, OrbAction.ExportKey))
            assertFalse("$a must be hidden", a in none)
        // A link needs both a download without a prompt and a prompt that was sent.
        assertFalse(OrbAction.LinkDownload in acts(ctx(places = true, unlinked = true)))
        assertTrue(OrbAction.LinkDownload in acts(ctx(places = true, unlinked = true, dispatch = true)))
        assertTrue(OrbAction.InstallModel in acts(ctx(places = true, mode = "lfm")))
        assertTrue(OrbAction.LoadModel in acts(ctx(places = true, mode = "lfm", installed = true)))
        assertFalse(OrbAction.InstallModel in acts(ctx(places = true, mode = "lfm", busy = true)))
        assertFalse(OrbAction.RunStudy in acts(ctx(places = true, auth = false, loaded = true)))
        assertTrue(OrbAction.RunStudy in acts(ctx(places = true, auth = true, loaded = true)))
        assertFalse(OrbAction.RunStudy in acts(ctx(places = true, auth = true, loaded = true, running = true)))
        assertTrue(OrbAction.ExportKey in acts(ctx(places = true, key = true)))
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
}

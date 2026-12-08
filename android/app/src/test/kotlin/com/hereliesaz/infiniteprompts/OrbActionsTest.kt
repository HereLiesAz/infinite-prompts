package com.hereliesaz.infiniteprompts

import compose.conveyance.ConveyWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbActionsTest {
    private fun ctx(open: Boolean = true, blank: Boolean = false, confirm: Boolean = false, auth: Boolean = false, sending: Boolean = false, places: Boolean = false) =
        OrbContext(open, blank, confirm, auth, sending, places)

    @Test fun noProviderOffersOpenFirst() = assertEquals(listOf(OrbAction.OpenProvider, OrbAction.Places), orbActions(ctx(open = false)))
    @Test fun blankPageOffersRetryFirst() = assertEquals(OrbAction.Retry, orbActions(ctx(blank = true)).first())
    @Test fun signedOutOffersTheConfirmOnceItCanBePressed() {
        assertEquals(OrbAction.SignedIn, orbActions(ctx(confirm = true)).first())
        assertTrue(OrbAction.SignedIn !in orbActions(ctx(confirm = false)))
    }
    @Test fun unlockedOffersGenerateFirstThenThePrompt() = assertEquals(
        listOf(OrbAction.Generate, OrbAction.Prompt, OrbAction.SendCurrent, OrbAction.Back, OrbAction.Reload, OrbAction.Places), orbActions(ctx(auth = true)),
    )
    @Test fun backAndRefreshAreOfferedOnceAProviderIsOpenAndNeverSend() {
        for (c in listOf(ctx(), ctx(confirm = true), ctx(auth = true))) assertTrue(OrbAction.Back in orbActions(c) && OrbAction.Reload in orbActions(c))
        assertTrue(OrbAction.Reload !in orbActions(ctx(open = false)))
    }
    @Test fun sendingYieldsInPlaceAndNothingElseSpawns() = assertEquals(listOf(OrbAction.Sending), orbActions(ctx(auth = true, sending = true)))
    @Test fun studyIsAPlaceOnlyOnceUnlocked() {
        assertTrue(OrbAction.PlaceStudy in orbActions(ctx(auth = true, places = true)))
        assertTrue(OrbAction.PlaceStudy !in orbActions(ctx(places = true)))
    }
    @Test fun everyOfferHasAtMostOneHeroic() {
        for (open in listOf(true, false)) for (blank in listOf(true, false)) for (confirm in listOf(true, false)) for (auth in listOf(true, false)) for (sending in listOf(true, false)) for (places in listOf(true, false))
            assertTrue(orbActions(ctx(open, blank, confirm, auth, sending, places)).count { it.weight == ConveyWeight.Heroic } <= 1)
    }
}

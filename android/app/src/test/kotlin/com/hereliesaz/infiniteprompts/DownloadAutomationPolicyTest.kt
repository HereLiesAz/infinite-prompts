package com.hereliesaz.infiniteprompts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadAutomationPolicyTest {
    @Test fun connectionRequiresCurrentSessionTopFrameAndSelectedHttpsProvider() {
        assertTrue(DownloadAutomationPolicy.connectionAllowed(true, true, true, true, true))
        assertFalse(DownloadAutomationPolicy.connectionAllowed(false, true, true, true, true))
        assertFalse(DownloadAutomationPolicy.connectionAllowed(true, false, true, true, true))
        assertFalse(DownloadAutomationPolicy.connectionAllowed(true, true, false, true, true))
        assertFalse(DownloadAutomationPolicy.connectionAllowed(true, true, true, false, true))
        assertFalse(DownloadAutomationPolicy.connectionAllowed(true, true, true, true, false))
    }

    @Test fun everyMessageMustRemainBoundToTheSamePortSessionEpochProviderAndOrigin() {
        assertTrue(DownloadAutomationPolicy.messageAllowed(true, true, true, true, true, true))
        assertFalse(DownloadAutomationPolicy.messageAllowed(false, true, true, true, true, true))
        assertFalse(DownloadAutomationPolicy.messageAllowed(true, false, true, true, true, true))
        assertFalse(DownloadAutomationPolicy.messageAllowed(true, true, false, true, true, true))
        assertFalse(DownloadAutomationPolicy.messageAllowed(true, true, true, false, true, true))
        assertFalse(DownloadAutomationPolicy.messageAllowed(true, true, true, true, false, true))
        assertFalse(DownloadAutomationPolicy.messageAllowed(true, true, true, true, true, false))
    }

    @Test fun observationSequencesAreStrictlyMonotonicAndBounded() {
        assertTrue(DownloadAutomationPolicy.validSequence(2, 3, 80))
        assertFalse(DownloadAutomationPolicy.validSequence(2, 2, 80))
        assertFalse(DownloadAutomationPolicy.validSequence(2, 1, 80))
        assertFalse(DownloadAutomationPolicy.validSequence(80, 81, 80))
        assertFalse(DownloadAutomationPolicy.validSequence(0, 0, 80))
    }

    @Test fun staleRequestIdsAndAmbiguousTargetsAreRejected() {
        assertTrue(DownloadAutomationPolicy.requestMatches("active", "active"))
        assertFalse(DownloadAutomationPolicy.requestMatches("active", "stale"))
        assertFalse(DownloadAutomationPolicy.requestMatches(null, "active"))
        assertFalse(DownloadAutomationPolicy.requestMatches("", ""))

    }
    @Test fun batchSizeIsPositiveAndBounded() {
        assertTrue(DownloadAutomationPolicy.validBatchSize(1, 50))
        assertTrue(DownloadAutomationPolicy.validBatchSize(50, 50))
        assertFalse(DownloadAutomationPolicy.validBatchSize(0, 50))
        assertFalse(DownloadAutomationPolicy.validBatchSize(51, 50))
    }

    @Test fun nativeDownloadMustArriveInsideTheActivationWindow() {
        assertTrue(DownloadAutomationPolicy.withinWindow(100L, 100L, 25L))
        assertTrue(DownloadAutomationPolicy.withinWindow(100L, 125L, 25L))
        assertFalse(DownloadAutomationPolicy.withinWindow(100L, 126L, 25L))
        assertFalse(DownloadAutomationPolicy.withinWindow(null, 110L, 25L))
        assertFalse(DownloadAutomationPolicy.withinWindow(120L, 110L, 25L))
    }

}

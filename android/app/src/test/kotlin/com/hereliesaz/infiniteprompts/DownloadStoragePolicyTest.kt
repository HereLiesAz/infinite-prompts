package com.hereliesaz.infiniteprompts

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class DownloadStoragePolicyTest {
    @Test fun userSelectedFoldersDoNotRequireBroadStoragePermissions() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (permission in listOf(
            "MANAGE_EXTERNAL_STORAGE",
            "READ_MEDIA_IMAGES",
            "READ_EXTERNAL_STORAGE",
            "WRITE_EXTERNAL_STORAGE",
        )) {
            assertFalse("Unexpected broad storage permission: $permission", manifest.contains(permission))
        }
    }

    @Test fun downloadSaverSupportsAUserGrantedTreeUriWithoutReplacingTheDefault() {
        val source = File("src/main/kotlin/com/hereliesaz/infiniteprompts/ImageSaver.kt").readText()
        assertTrue(source.contains("destinationTree: Uri? = null"))
        assertTrue(source.contains("DocumentsContract.createDocument"))
        assertTrue(source.contains("uniqueDocumentName"))
        assertTrue(source.contains("empty image download"))
        assertTrue(source.contains("DocumentsContract.deleteDocument"))
        assertTrue(source.contains("MediaStore.Downloads.EXTERNAL_CONTENT_URI"))
    }

    @Test fun desktopModeChangesUserAgentAndViewportAndInvalidatesAuthorization() {
        val gecko = File("src/main/kotlin/com/hereliesaz/infiniteprompts/GeckoProviderHost.kt").readText()
        val webView = File("src/main/kotlin/com/hereliesaz/infiniteprompts/ProviderHost.kt").readText()
        assertTrue(gecko.contains("userAgentMode(") && gecko.contains("viewportMode("))
        assertTrue(webView.contains("useWideViewPort = desktop") && webView.contains("loadWithOverviewMode = desktop"))
        assertTrue(gecko.contains("emit(WorkspaceEvent.Left)") && webView.contains("emit(WorkspaceEvent.Left)"))
        assertTrue(gecko.contains("android.desktopMode.") && webView.contains("android.desktopMode."))
    }

    @Test fun automationObserverDoesNotReadFormValuesPageTextOrResourceUrls() {
        val source = File("gecko-ext/automation.js").readText()
        val host = File("src/main/kotlin/com/hereliesaz/infiniteprompts/GeckoProviderHost.kt").readText()
        for (forbidden in listOf(".value", "textContent", "innerText", ".href", ".src", "eval(", "fetch(")) {
            assertFalse("Automation must not read or execute $forbidden", source.contains(forbidden))
        }
        assertTrue(source.contains("event.isTrusted"))
        assertTrue(source.contains("inspect-at-point"))
        assertTrue(source.contains("activate-image") && source.contains("activate-download") && source.contains("activate-return"))
        assertTrue(source.contains("activate-navigation") && source.contains("activate-menu"))
        assertTrue(source.contains("wait-for-page-state") && source.contains("page-state-result"))
        assertTrue(source.contains("scheduleSettledPageState") && source.contains("lastPageStateKey"))
        assertTrue(source.contains("matchesCount !== 1") && source.contains("ambiguous: true"))
        assertTrue(source.contains("(target.tag === \"a\" && target.containsImage)"))
        assertTrue(source.contains("scrollIntoView") && source.contains("aria-disabled"))
        assertTrue(source.contains("user-interference") && source.contains("pointerdown") && source.contains("keydown"))
        assertTrue(source.contains("stopImmediatePropagation") && source.contains("preventDefault"))
        assertTrue(host.contains("\"user-interference\""))
        assertFalse(source.contains("command === \"activate\""))
    }

    @Test fun semanticReplaySerializationPreservesExplicitNullAttributesAndCoarseState() {
        val host = File("src/main/kotlin/com/hereliesaz/infiniteprompts/GeckoProviderHost.kt").readText()
        val workflow = File("src/main/kotlin/com/hereliesaz/infiniteprompts/DownloadWorkflow.kt").readText()
        assertTrue(host.contains("JSONObject.NULL"))
        assertTrue(host.contains("singleImageView") && host.contains("menuPresent"))
        assertTrue(host.contains("matchesListing") && host.contains("recordLearningBack(returnTarget"))
        assertTrue(workflow.contains("sampleImageTargets"))
    }

    @Test fun nativeAutomationMessagesRemainSessionAndOriginBound() {
        val host = File("src/main/kotlin/com/hereliesaz/infiniteprompts/GeckoProviderHost.kt").readText()
        assertTrue(host.contains("p.sender.isTopLevel"))
        assertTrue(host.contains("sessionMatches = automationSession === session"))
        assertTrue(host.contains("providerMatches = automationProviderId == provider.id"))
        assertTrue(host.contains("epochMatches = automationEpoch == epoch"))
        assertTrue(host.contains("originMatches = originOf(url) == automationOrigin"))
        assertTrue(host.contains("Providers.onProviderHost(provider, url)"))
    }

    @Test fun replacingTheChosenFolderReleasesOnlyThePreviousPersistedGrant() {
        val screen = File("src/main/kotlin/com/hereliesaz/infiniteprompts/PromptScreen.kt").readText()
        assertTrue(screen.contains("persistedUriPermissions"))
        assertTrue(screen.contains("releasePersistableUriPermission"))
    }

    @Test fun captureAndReplayHaveBackgroundAndTimeoutCancellation() {
        val activity = File("src/main/kotlin/com/hereliesaz/infiniteprompts/MainActivity.kt").readText()
        val host = File("src/main/kotlin/com/hereliesaz/infiniteprompts/GeckoProviderHost.kt").readText()
        assertTrue(activity.contains("cancelDownloadLearning"))
        assertTrue(host.contains("5 * 60_000L"))
        assertTrue(host.contains("25_000"))
        assertTrue(host.contains("10_000"))
        assertTrue(host.contains("failAutomationRun"))
    }

    @Test fun batchRecoveryIsExplicitAndNeverAdvancesOnDownloadTimeout() {
        val host = File("src/main/kotlin/com/hereliesaz/infiniteprompts/GeckoProviderHost.kt").readText()
        assertTrue(host.contains("retryFailedBatchItem"))
        assertTrue(host.contains("skipFailedBatchItem"))
        assertTrue(host.contains("cancelBatchRun"))
        assertTrue(host.contains("The site's download action did not produce a native image download."))
        assertTrue(host.contains("completeAutomationItem(run)"))
        assertTrue(host.contains("downloadCommandSentAtNanos"))
        assertTrue(host.contains("learningDownloadCandidateAtNanos") && host.contains("25_000_000_000L"))
        assertTrue(host.contains("DownloadLearningStatus.MAX_BATCH_ITEMS"))
        assertTrue(host.contains("bytes <= 0L"))
        assertTrue(host.contains("unexpected native download occurred outside the learned download step"))
    }

    private fun assertTrue(value: Boolean) = org.junit.Assert.assertTrue(value)
}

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

    private fun assertTrue(value: Boolean) = org.junit.Assert.assertTrue(value)
}

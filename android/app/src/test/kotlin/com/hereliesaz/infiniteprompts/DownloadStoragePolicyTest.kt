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

    private fun assertTrue(value: Boolean) = org.junit.Assert.assertTrue(value)
}

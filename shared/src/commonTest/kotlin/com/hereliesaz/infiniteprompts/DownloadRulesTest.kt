package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadRulesTest {
    @Test fun neitherTheNameNorTheTypeAloneMakesAnImage() {
        assertTrue(DownloadRules.isImage("image/png", "a.png"))
        assertTrue(DownloadRules.isImage(null, "a.webp"))
        assertFalse(DownloadRules.isImage("text/html", "a.png"))
        assertFalse(DownloadRules.isImage("image/png", "a.apk"))
    }
}

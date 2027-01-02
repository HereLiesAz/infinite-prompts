package com.hereliesaz.infiniteprompts

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Untinted icons in the orb's dialog (the add-chunk +) once drew black on its dark face. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DialogInkTest {
    @get:Rule val rule = createComposeRule()

    @Test fun dialogContentIsInkedForTheDarkFace() {
        var ink = Color.Unspecified
        var expected = Color.Unspecified
        rule.setContent { InfinitePromptsTheme { expected = MaterialTheme.colorScheme.onSurface; DialogInk { ink = LocalContentColor.current } } }
        rule.waitForIdle()
        assertEquals(expected, ink)
        assertNotEquals(Color.Black, ink)
    }
}

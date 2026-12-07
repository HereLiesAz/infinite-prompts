package com.hereliesaz.infiniteprompts

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A blank launch must fail CI. This starts the real [MainActivity] and asserts what Az specified: the provider site's
 * WebView fills the window, the prompt panel floats over it from the first frame (locked, nothing sendable), the
 * provider is being opened without a tap, and the panel hides and shows. It cannot prove the WebView renders a site
 * or that sign-in works; that needs a device. API 34 because Robolectric needs JDK 21 for API 35+ and CI runs 17.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun webViews(v: View, out: MutableList<WebView> = mutableListOf()): List<WebView> {
        if (v is WebView) out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) webViews(v.getChildAt(i), out)
        return out
    }

    @Test fun launchShowsTheProviderPageAndTheFloatingCard() {
        rule.onNodeWithTag("provider-web").assertExists()
        rule.onNodeWithTag("prompt-sheet").assertExists()
        rule.onNodeWithTag("prompt-panel").assertExists()
        rule.onNodeWithTag("premise").assertExists()
        assertEquals("exactly one WebView is in the window", 1, webViews(rule.activity.window.decorView).size)
    }

    @Test fun launchOpensTheProviderWithoutATapButStaysLocked() {
        rule.onNodeWithTag("confirm").assertExists()
        rule.onNodeWithText("Generate & send").assertIsNotEnabled()
        rule.onNodeWithTag("popup-window").assertDoesNotExist()
    }

    @Test fun cardIsCompactUntilExpanded() {
        rule.onNodeWithText("Send current prompt").assertDoesNotExist()
        rule.onNodeWithTag("expand").performClick()
        rule.onNodeWithText("Send current prompt").assertIsNotEnabled()
    }

    @Test fun cardHidesToAnOrbAndTheOrbBringsItBack() {
        rule.onNodeWithTag("toggle-panel").performClick()
        rule.onNodeWithTag("prompt-sheet").assertDoesNotExist()
        rule.onNodeWithTag("provider-web").assertExists()
        rule.onNodeWithTag("orb").performClick()
        rule.onNodeWithTag("prompt-panel").assertExists()
    }

    @Test fun theStudyScreenOpensFromThePanel() {
        rule.onNodeWithTag("expand").performClick()
        rule.onNodeWithTag("study-toggle").performScrollTo().performClick()
        rule.onNodeWithTag("study").assertExists()
        rule.onNodeWithTag("study-start").assertExists()
    }
}

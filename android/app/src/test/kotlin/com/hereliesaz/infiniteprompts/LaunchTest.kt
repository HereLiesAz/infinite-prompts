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

    @Test fun launchShowsTheProviderPageAndTheFloatingPanel() {
        rule.onNodeWithTag("provider-bar").assertExists()
        rule.onNodeWithTag("provider-web").assertExists()
        rule.onNodeWithTag("prompt-panel").assertExists()
        rule.onNodeWithTag("premise").assertExists()
        assertEquals("exactly one WebView is in the window", 1, webViews(rule.activity.window.decorView).size)
    }

    @Test fun launchOpensTheProviderWithoutATapButStaysLocked() {
        // "Close" replaces "Open provider" only once a provider has been opened.
        rule.onNodeWithText("Close").assertExists()
        rule.onNodeWithTag("locked-note").assertExists()
        rule.onNodeWithText("Generate & send").assertIsNotEnabled()
        rule.onNodeWithText("Send current prompt").assertIsNotEnabled()
    }

    @Test fun panelHidesAndShowsFromLaunch() {
        rule.onNodeWithText("Hide prompts").performClick()
        rule.onNodeWithTag("prompt-sheet").assertDoesNotExist()
        rule.onNodeWithTag("orb").assertExists()
        rule.onNodeWithTag("provider-web").assertExists()
        rule.onNodeWithText("Show prompts").performClick()
        rule.onNodeWithTag("prompt-panel").assertExists()
    }

    @Test fun theOrbBringsTheHiddenPanelBack() {
        rule.onNodeWithText("Hide prompts").performClick()
        rule.onNodeWithTag("orb").performClick()
        rule.onNodeWithTag("prompt-panel").assertExists()
    }

    @Test fun theHandleShrinksTheSheetToAPeek() {
        rule.onNodeWithTag("sheet-handle").performClick()
        rule.onNodeWithTag("peek-status").assertExists()
        rule.onNodeWithTag("prompt-panel").assertDoesNotExist()
    }

    @Test fun theStudyScreenOpensFromThePanel() {
        rule.onNodeWithTag("study-toggle").performScrollTo().performClick()
        rule.onNodeWithTag("study").assertExists()
        rule.onNodeWithTag("study-start").assertExists()
    }
}

package com.hereliesaz.infiniteprompts

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A blank launch must fail CI. This starts the real [MainActivity] and asserts what Az specified: the provider site's
 * WebView fills the remaining window below optional non-overlapping guidance and the orb is on screen from the first frame, with the provider being opened without a
 * tap and nothing sendable until sign-in is confirmed. It cannot prove the WebView renders a site or that sign-in
 * works; that needs a device. API 34 because Robolectric needs JDK 21 for API 35+ and CI runs 17.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchTest {
    /** The engine's native libraries do not load under Robolectric: the WebView host stands in, and the default is restored after. */
    private val webViewHost = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val saved = MainActivity.hostFactory
                MainActivity.hostFactory = { a, c, e -> ProviderHost(a, c, e) }
                try { base.evaluate() } finally { MainActivity.hostFactory = saved }
            }
        }
    }
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val chain: RuleChain = RuleChain.outerRule(webViewHost).around(compose)
    private val rule get() = compose

    private fun webViews(v: View, out: MutableList<WebView> = mutableListOf()): List<WebView> {
        if (v is WebView) out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) webViews(v.getChildAt(i), out)
        return out
    }

    private val orbFace = SemanticsMatcher("the orb") { node ->
        node.config.getOrNull(SemanticsActions.OnClick)?.label.let { it == "Open actions" || it == "Close actions" }
    }

    private fun action(a: OrbAction) = hasContentDescription(a.label)

    @Test fun launchShowsTheProviderPageAndTheOrb() {
        rule.onNodeWithTag("provider-web").assertExists()
        rule.waitForIdle()
        rule.onNode(orbFace).assertExists()
        assertEquals("exactly one WebView is in the window", 1, webViews(rule.activity.window.decorView).size)
    }

    @Test fun launchIsLockedUntilSignInIsConfirmed() {
        rule.onNode(orbFace).performClick()
        rule.onNode(action(OrbAction.Generate)).assertDoesNotExist()
        rule.onNode(action(OrbAction.Prompt)).assertDoesNotExist()
        rule.onNode(action(OrbAction.SendCurrent)).assertDoesNotExist()
        rule.onNodeWithTag("popup-window").assertDoesNotExist()
    }

    @Test fun theFavoritesAreTheOtherProvidersAndLiveInTheOrb() {
        rule.onNode(orbFace).performClick()
        rule.onNode(action(OrbAction.Places)).performClick()
        rule.onNode(hasContentDescription("Switch to ChatGPT")).assertExists()
    }

    @Test fun lockedTableOffersNothingThatSends() {
        val locked = listOf(
            OrbContext(providerOpen = false, blank = false, confirmEnabled = false, authorized = false, sending = false, placesOpen = false),
            OrbContext(providerOpen = true, blank = false, confirmEnabled = true, authorized = false, sending = false, placesOpen = false),
            OrbContext(providerOpen = true, blank = true, confirmEnabled = false, authorized = false, sending = false, placesOpen = false),
            OrbContext(providerOpen = true, blank = false, confirmEnabled = true, authorized = false, sending = false, placesOpen = true),
        ).flatMap { orbActions(it) }.map { it.action }
        assertTrue(locked.none { it == OrbAction.Generate || it == OrbAction.SendCurrent || it == OrbAction.Prompt })
        assertFalse(locked.contains(OrbAction.RunStudy))
    }
    @Test fun theHelpChipDoesNotCoverTheProviderViewport() {
        rule.waitForIdle()
        val guidance = rule.onNodeWithTag("provider-guidance").fetchSemanticsNode().boundsInRoot
        val page = rule.onNodeWithTag("provider-web").fetchSemanticsNode().boundsInRoot
        assertTrue("guidance ends before any provider content begins", guidance.bottom <= page.top)
        assertTrue("provider retains a visible viewport", page.height > 0f)
    }

    @Test fun launchOpensTheProviderSiteWithoutATap() {
        rule.waitForIdle()
        val page = webViews(rule.activity.window.decorView).single()
        assertEquals(Providers.get("midjourney")!!.url, org.robolectric.Shadows.shadowOf(page).lastLoadedUrl)
    }
}

/** The factory the app ships, unreplaced: whatever the engine does on this machine, the launch is not blank. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DefaultHostLaunchTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun theShippedHostShowsThePageAreaAndTheGuidance() {
        rule.waitForIdle()
        rule.onNodeWithTag("provider-web").assertExists()
        rule.onNodeWithTag("provider-guidance").assertExists()
    }
}

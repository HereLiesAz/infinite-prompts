package com.hereliesaz.infiniteprompts

import android.graphics.Bitmap
import android.view.View
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A provider page that loads, passes the composer probe and accepts every send; it records what it was given. */
private class AcceptingHost(view: View, private val events: (WorkspaceEvent) -> Unit) : PageHost {
    val sent = mutableListOf<String>()
    override val views = MutableStateFlow(view)
    override val popup = MutableStateFlow<View?>(null)
    override val iconLoads = MutableStateFlow<PageIconLoad?>(null)
    override fun open(provider: String) = events(WorkspaceEvent.Ready(provider, true))
    override fun check(requestId: String, provider: String) = events(WorkspaceEvent.Result(requestId, true, "ready", "verified"))
    override fun send(requestId: String, provider: String, prompt: String) { sent += prompt; events(WorkspaceEvent.Result(requestId, true, "clicked", "clicked")) }
    override fun close() {}
    override fun lock() {}
    override fun setExpanded(expanded: Boolean) {}
    override fun closePopup() {}
    override fun canGoBack() = false
    override fun goBack() = false
    override fun reload() {}
    override fun currentUrl(): String? = null
    override fun loadUrl(url: String) {}
    override fun selectComposerTarget(target: ComposerTarget) {}
    override fun inspectImage(target: ComposerTarget, onResult: (String?) -> Unit) = onResult(null)
    override fun hover(target: ComposerTarget, onResult: (HoverKind) -> Unit) = onResult(HoverKind.NONE)
    override fun retargetComposer(target: ComposerTarget, onResult: (Boolean) -> Unit) = onResult(false)
    override fun start() {}
    override fun destroy() {}
}

/** Confirm sign-in, then Generate and send, through the real screen: the prompt must reach the page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SendFlowTest {
    private var host: AcceptingHost? = null
    private val fakeHost = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val saved = MainActivity.hostFactory
                MainActivity.hostFactory = { activity, _, events -> AcceptingHost(View(activity), events).also { host = it } }
                try { base.evaluate() } finally { MainActivity.hostFactory = saved }
            }
        }
    }
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val chain: RuleChain = RuleChain.outerRule(fakeHost).around(compose)

    private val orbFace = SemanticsMatcher("the orb") { node ->
        node.config.getOrNull(SemanticsActions.OnClick)?.label.let { it == "Open actions" || it == "Close actions" }
    }

    private fun press(action: OrbAction) {
        compose.waitForIdle()
        compose.onNode(orbFace).performClick()
        compose.onNode(hasContentDescription(action.label)).performClick()
        compose.waitForIdle()
    }

    @Test fun generateAndSendReachesTheConfirmedPage() {
        press(OrbAction.SignedIn)
        press(OrbAction.Generate)
        val sent = host!!.sent
        assertEquals("one press, one send", 1, sent.size)
        assertTrue("the prompt carries the fixed suffix", sent.single().length > Grammar.SUFFIX.length && sent.single().contains(Grammar.SUFFIX))
    }
}

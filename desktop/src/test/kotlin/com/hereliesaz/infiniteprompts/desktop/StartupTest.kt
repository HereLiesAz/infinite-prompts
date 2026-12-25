package com.hereliesaz.infiniteprompts.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.hereliesaz.infiniteprompts.KeyValueStore
import com.hereliesaz.infiniteprompts.PromptController
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

class StartupTest {
    private object NoStore : KeyValueStore {
        override fun get(key: String): String? = null
        override fun put(key: String, value: String) {}
    }

    /** The first screen is never hollow: the message and the panel, with its send controls present and locked. */
    @OptIn(ExperimentalTestApi::class)
    @Test fun theLockedPanelIsOnScreenBeforeTheBrowserExists() = runComposeUiTest {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val controller = PromptController(scope, LateTransport(), { "id" }, NoStore) { 0.5 }
        setContent { InfinitePromptsTheme { StartupScreen(controller, "Preparing", 0.5f, scope) } }
        onNodeWithText("Preparing").assertIsDisplayed()
        onNodeWithText("Premise").assertExists()
        onNodeWithText("Generate & send").assertIsNotEnabled()
        onNodeWithText("Send current prompt").assertIsNotEnabled()
    }

    @Test fun onlyTheMainFrameIsHeldToHttps() {
        assertFalse(NavigationPolicy.allows("data:text/html,x", mainFrame = true))
        assertTrue(NavigationPolicy.allows("data:text/html,x", mainFrame = false))
        assertFalse(NavigationPolicy.allows("file:///etc/passwd", mainFrame = false))
        assertFalse(NavigationPolicy.allows("http://chatgpt.com/", mainFrame = false))
        assertTrue(NavigationPolicy.allowsPopup("https://accounts.google.com/"))
        assertFalse(NavigationPolicy.allowsPopup("javascript:alert(1)"))
    }
}

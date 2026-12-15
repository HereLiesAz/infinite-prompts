package com.hereliesaz.infiniteprompts

import android.view.View
import kotlinx.coroutines.flow.StateFlow

/**
 * The provider page and its transport, whatever engine draws it. [PromptScreen] and [MainActivity] know only this:
 * the engine (GeckoView in the app, a plain View in tests) is behind it. Main thread only.
 */
interface PageHost : WorkspaceTransport {
    /** The current page view. Replaced (never reused) after Close, a blank page or a crash. */
    val views: StateFlow<View>
    /** The sign-in window the page opened (window.open), shown above the page; null when none. */
    val popup: StateFlow<View?>
    fun closePopup()
    fun canGoBack(): Boolean
    /** Back inside the provider page; false when there is nowhere to go. */
    fun goBack(): Boolean
    fun reload()
    /** The address of the page now showing, or null. */
    fun currentUrl(): String?
    /** Load [url] in the main page. https only; anything else is ignored. */
    fun loadUrl(url: String)
    /** Select the orb's point before the explicit read-only confirmation probe. */
    fun selectComposerTarget(target: ComposerTarget)
    fun start()
    fun destroy()
}

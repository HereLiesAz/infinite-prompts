package com.hereliesaz.infiniteprompts

import android.graphics.Bitmap
import android.view.View
import kotlinx.coroutines.flow.StateFlow

/** A completed main-page load; the sequence changes even for a reload of the same URL. */
data class PageIconLoad(val url: String, val sequence: Long, val icon: Bitmap? = null)

/**
 * The provider page and its transport, whatever engine draws it. [PromptScreen] and [MainActivity] know only this:
 * the engine (GeckoView in the app, a plain View in tests) is behind it. Main thread only.
 */
interface PageHost : WorkspaceTransport {
    /** The current page view. Replaced (never reused) after Close, a blank page or a crash. */
    val views: StateFlow<View>
    /** The sign-in window the page opened (window.open), shown above the page; null when none. */
    val popup: StateFlow<View?>
    /** Successful main-page loads, never sign-in popups. Used only to refresh bookmark artwork. */
    val iconLoads: StateFlow<PageIconLoad?>
    fun closePopup()
    fun canGoBack(): Boolean
    /** Back inside the provider page; false when there is nowhere to go. */
    fun goBack(): Boolean
    fun reload()
    /** Current provider's persisted desktop/mobile rendering preference. */
    fun isDesktopMode(): Boolean = false
    /** Changes user-agent and viewport mode, reloads the same page, and invalidates composer authorization. */
    fun setDesktopMode(enabled: Boolean): Boolean = false
    /** The address of the page now showing, or null. */
    fun currentUrl(): String?
    /** Load [url] in the main page. https only; anything else is ignored. */
    fun loadUrl(url: String)
    /** Select the orb's point before the explicit read-only confirmation probe. */
    fun selectComposerTarget(target: ComposerTarget)
    /** Read-only image identity at an explicit orb drop. Null means miss or stale page. */
    fun inspectImage(target: ComposerTarget, onResult: (String?) -> Unit)
    /** Read-only: what is under [target] now. Answers at most once; [HoverKind.NONE] when unsure. */
    fun hover(target: ComposerTarget, onResult: (HoverKind) -> Unit)
    /**
     * The orb was dropped on a text box after sign-in was confirmed (a provider moves its composer as a conversation
     * starts): run the read-only probe there and, only if it passes, make it the send target. Never grants authorization;
     * a failed probe leaves the previous target.
     */
    fun retargetComposer(target: ComposerTarget, onResult: (Boolean) -> Unit)
    fun start()
    fun destroy()
}

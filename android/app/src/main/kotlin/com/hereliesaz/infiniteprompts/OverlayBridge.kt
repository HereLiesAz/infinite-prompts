package com.hereliesaz.infiniteprompts

import android.webkit.JavascriptInterface

/**
 * The only native surface exposed to JavaScript, and only to the bundled overlay origin. Every method
 * validates its arguments; none takes a URL, script or file path. Calls arrive on a binder thread.
 */
class OverlayBridge(private val host: Host) {
    interface Host {
        fun openProvider(id: String)
        fun closeProvider()
        fun check(requestId: String, provider: String)
        fun send(requestId: String, provider: String, prompt: String)
        fun setExpanded(expanded: Boolean)
        fun modelState(): String
        fun installModel()
        fun saveText(name: String, text: String)
        fun lock()
        fun reject(requestId: String, message: String)
    }

    private val id = Regex("^[A-Za-z0-9-]{1,100}$")
    private val fileName = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$")

    /** A rejected call still answers, so the overlay never waits out a timeout for something never attempted. */
    private fun refuse(requestId: String, message: String) {
        if (id.matches(requestId)) host.reject(requestId, message)
    }

    @JavascriptInterface fun open(provider: String, @Suppress("UNUSED_PARAMETER") url: String) {
        if (Providers.get(provider) != null) host.openProvider(provider)
    }
    @JavascriptInterface fun close() = host.closeProvider()
    @JavascriptInterface fun lock() = host.lock()
    @JavascriptInterface fun check(requestId: String, provider: String) {
        if (Providers.get(provider) == null) return refuse(requestId, "Unknown provider.")
        if (id.matches(requestId)) host.check(requestId, provider)
    }
    @JavascriptInterface fun send(requestId: String, provider: String, prompt: String) {
        when {
            Providers.get(provider) == null -> refuse(requestId, "Unknown provider.")
            prompt.isBlank() -> refuse(requestId, "Invalid prompt.")
            prompt.length > ComposerScript.MAX_PROMPT -> refuse(requestId, "Prompt is too long for the provider (limit ${ComposerScript.MAX_PROMPT} characters).")
            id.matches(requestId) -> host.send(requestId, provider, prompt)
        }
    }
    @JavascriptInterface fun setExpanded(expanded: Boolean) = host.setExpanded(expanded)
    @JavascriptInterface fun modelState(): String = host.modelState()
    @JavascriptInterface fun installModel() = host.installModel()
    /** Returns false, instead of failing silently, when the export is refused. */
    @JavascriptInterface fun saveText(name: String, text: String): Boolean {
        if (!fileName.matches(name) || name.contains("..") || text.length > 5_000_000) return false
        host.saveText(name, text)
        return true
    }
}

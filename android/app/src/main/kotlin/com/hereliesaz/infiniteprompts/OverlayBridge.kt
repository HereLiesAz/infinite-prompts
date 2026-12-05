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
    }

    private val id = Regex("^[A-Za-z0-9-]{1,100}$")

    @JavascriptInterface fun open(provider: String, @Suppress("UNUSED_PARAMETER") url: String) {
        if (Providers.get(provider) != null) host.openProvider(provider)
    }
    @JavascriptInterface fun close() = host.closeProvider()
    @JavascriptInterface fun check(requestId: String, provider: String) {
        if (id.matches(requestId) && Providers.get(provider) != null) host.check(requestId, provider)
    }
    @JavascriptInterface fun send(requestId: String, provider: String, prompt: String) {
        if (id.matches(requestId) && Providers.get(provider) != null && prompt.isNotBlank() && prompt.length <= ComposerScript.MAX_PROMPT) {
            host.send(requestId, provider, prompt)
        }
    }
    @JavascriptInterface fun setExpanded(expanded: Boolean) = host.setExpanded(expanded)
    @JavascriptInterface fun modelState(): String = host.modelState()
    @JavascriptInterface fun installModel() = host.installModel()
    @JavascriptInterface fun saveText(name: String, text: String) {
        if (name.length in 1..100 && !name.contains('/') && !name.contains('\\') && text.length <= 5_000_000) host.saveText(name, text)
    }
}

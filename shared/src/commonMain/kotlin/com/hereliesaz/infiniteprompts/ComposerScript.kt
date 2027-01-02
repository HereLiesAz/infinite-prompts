package com.hereliesaz.infiniteprompts

/**
 * A user-selected point in the visible browser viewport, normalized to 0..<1 on each axis.
 * [key] is the read-only probe's page/element identity; it is required for targeted sends.
 * No native capability or executable text travels with it.
 */
data class ComposerTarget(val x: Double, val y: Double, val key: String? = null) {
    init { require(x >= 0.0 && x < 1.0 && y >= 0.0 && y < 1.0); require(key == null || key.length in 1..4096) }

    /** JSON literal for the fixed composer protocol. */
    fun asJson(): String = "{\"x\":$x,\"y\":$y,\"key\":${key?.let(ComposerScript::quote) ?: "null"}}"
}

/** What the page has under the orb. Anything unrecognized is [NONE]. */
enum class HoverKind {
    NONE, TEXT, IMAGE;

    companion object {
        fun of(word: String) = when (word) { "text" -> TEXT; "image" -> IMAGE; else -> NONE }
    }
}

/**
 * Builds the page script from the shared composer source (extension/composer.mjs, bundled as composer.js).
 * The script writes only into a single, empty, visible, recognized composer on a recognized HTTPS host;
 * it reports back once through the message listener that native code registered for provider origins.
 * The prompt is passed as a quoted literal, never concatenated into code. Shared by every native host (Android WebView,
 * desktop embedded browser) so the injected script is identical.
 */
object ComposerScript {
    const val HOST_OBJECT = "__infiniteHost"
    const val MAX_PROMPT = 8000

    /** A JavaScript string literal for [value]: JSON string escaping (also valid JavaScript): quote, backslash, `/`, control characters, and U+2028/U+2029. Android used `JSONObject.quote`, which may differ in rare characters; the result is the same JavaScript string either way. */
    fun quote(value: String): String = buildString {
        append('"')
        for (c in value) {
            when {
                c == '"' || c == '\\' || c == '/' -> append('\\').append(c)
                c == '\b' -> append("\\b")
                c == '\t' -> append("\\t")
                c == '\n' -> append("\\n")
                c == '\u000C' -> append("\\f")
                c == '\r' -> append("\\r")
                c <= '\u001F' || c == '\u2028' || c == '\u2029' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
        }
        append('"')
    }

    /** Build a fixed adapter call; [target] is present only when the user selected a browser point. */
    fun build(source: String, provider: String, prompt: String, submit: Boolean, probe: Boolean, id: String, target: ComposerTarget? = null): String {
        require(Providers.get(provider) != null) { "Unknown provider" }
        require(prompt.length <= MAX_PROMPT) { "Prompt too long" }
        require(source.contains("export async function fillAndMaybeSubmit")) { "Composer source changed" }
        val body = source.replace("export ", "")
        val q = ::quote
        return "(function(){" +
            "const __post=r=>window.$HOST_OBJECT.postMessage(JSON.stringify(Object.assign({id:${q(id)}},r)));" +
            "try{\n$body\n;" +
            "fillAndMaybeSubmit(adapters[${q(provider)}],${q(prompt)},$submit,$probe" + (target?.let { ",${it.asJson()}" } ?: "") + ")" +
            ".then(__post,e=>__post({state:'stop',reason:String((e&&e.message)||e)}));" +
            "}catch(e){__post({state:'stop',reason:'Composer script failed.'});}" +
            "})();"
    }
    /** Fixed read-only "what is under the orb" test; its only reply is [HoverKind]'s word. */
    fun hoverProbe(source: String, provider: String, id: String, target: ComposerTarget): String {
        require(Providers.get(provider) != null)
        require(source.contains("export async function underOrb"))
        return "(function(){const post=r=>window.$HOST_OBJECT.postMessage(JSON.stringify(Object.assign({id:${quote(id)}},r)));try{\n" +
            source.replace("export ", "") + "\n;underOrb(adapters[${quote(provider)}],${target.asJson()}).then(post,()=>post({state:'hover',kind:'none'}));" +
            "}catch(e){post({state:'hover',kind:'none'});}})();"
    }

    /** Fixed read-only image hit test; its only reply is a resource fingerprint or a miss. */
    fun imageProbe(source: String, provider: String, id: String, target: ComposerTarget): String {
        require(Providers.get(provider) != null)
        require(source.contains("export async function inspectImage"))
        return "(function(){const post=r=>window.$HOST_OBJECT.postMessage(JSON.stringify(Object.assign({id:${quote(id)}},r)));try{\n" +
            source.replace("export ", "") + "\n;inspectImage(adapters[${quote(provider)}],${target.asJson()}).then(post,()=>post({state:'image-miss'}));" +
            "}catch(e){post({state:'image-miss'});}})();"
    }
}

package com.hereliesaz.infiniteprompts

import org.json.JSONObject

/**
 * Builds the page script from the shared composer source (extension/composer.mjs, bundled as composer.js).
 * The script writes only into a single, empty, visible, recognized composer on a recognized HTTPS host;
 * it reports back once through the message listener that native code registered for provider origins.
 * The prompt is passed as a quoted literal, never concatenated into code.
 */
object ComposerScript {
    const val HOST_OBJECT = "__infiniteHost"
    const val MAX_PROMPT = 8000

    fun build(source: String, provider: String, prompt: String, submit: Boolean, probe: Boolean, id: String): String {
        require(Providers.get(provider) != null) { "Unknown provider" }
        require(prompt.length <= MAX_PROMPT) { "Prompt too long" }
        require(source.contains("export async function fillAndMaybeSubmit")) { "Composer source changed" }
        val body = source.replace("export ", "")
        val q = { value: String -> JSONObject.quote(value) }
        return "(function(){" +
            "const __post=r=>window.$HOST_OBJECT.postMessage(JSON.stringify(Object.assign({id:${q(id)}},r)));" +
            "try{\n$body\n;" +
            "fillAndMaybeSubmit(adapters[${q(provider)}],${q(prompt)},$submit,$probe)" +
            ".then(__post,e=>__post({state:'stop',reason:String((e&&e.message)||e)}));" +
            "}catch(e){__post({state:'stop',reason:'Composer script failed.'});}" +
            "})();"
    }
}

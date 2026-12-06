package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The model context, premise filter and chat template must match the JavaScript and the pinned Jinja template exactly. */
class LocalPromptParityTest {
    private val golden = Json.parseToJsonElement(File("../tests/fixtures/local-prompt-golden.json").readText()).jsonObject
    private val tokenizer = Lfm3Tokenizer(
        File("../vendor/lfm3/tokenizer.json").listFiles { f -> f.name.endsWith(".part") }!!.sortedBy { it.name }.joinToString("") { it.readText() },
    )

    private fun strings(o: kotlinx.serialization.json.JsonElement) = o.jsonArray.map { it.jsonPrimitive.content }

    @Test fun systemAndUserContextMatchJavaScript() {
        assertEquals(golden.getValue("system").jsonPrimitive.content, LocalPrompt.SYSTEM)
        for (case in golden.getValue("contexts").jsonArray.map { it.jsonObject }) {
            val input = case.getValue("input").jsonObject
            val gap = (input["gap"] as? JsonObject)?.let { g ->
                Gap(g.getValue("anchor").jsonPrimitive.content, g.getValue("remote").jsonPrimitive.content, strings(g.getValue("bridges")), instruction = g["instruction"]?.jsonPrimitive?.content)
            }
            val actual = LocalPrompt.userContent(
                input.getValue("mode").jsonPrimitive.content, input.getValue("seed").jsonPrimitive.content, gap,
                strings(input.getValue("liked")), strings(input.getValue("rejected")), strings(input.getValue("recent")),
            )
            assertEquals(case.getValue("user").jsonPrimitive.content, actual, input.toString())
        }
    }

    @Test fun premiseFilterMatchesJavaScript() {
        val clean = golden.getValue("clean").jsonObject
        val avoid = strings(clean.getValue("avoid"))
        for (case in clean.getValue("cases").jsonArray.map { it.jsonObject }) {
            val raw = case.getValue("raw").let { if (it is JsonNull) null else if (it.jsonPrimitive.isString) it.jsonPrimitive.content else return@let null }
            val expected = case.getValue("out").let { if (it is JsonNull) null else it.jsonPrimitive.content }
            if (case.getValue("raw").let { it !is JsonNull && !it.jsonPrimitive.isString }) continue // a non-string is not representable in Kotlin's types
            assertEquals(expected, LocalPrompt.cleanPremise(raw, avoid), case.getValue("raw").toString())
        }
    }

    @Test fun chatTemplateAndItsTokenIdsMatchTheJinjaTemplate() {
        for (case in Json.parseToJsonElement(File("../tests/fixtures/chat-template-golden.json").readText()).jsonArray.map { it.jsonObject }) {
            val messages = case.getValue("messages").jsonArray.map { it.jsonObject }
            val text = LocalPrompt.chatText(messages[0].getValue("content").jsonPrimitive.content, messages[1].getValue("content").jsonPrimitive.content)
            assertEquals(case.getValue("text").jsonPrimitive.content, text)
            assertEquals(case.getValue("ids").jsonArray.map { it.jsonPrimitive.int }, tokenizer.encode(text))
        }
    }
}

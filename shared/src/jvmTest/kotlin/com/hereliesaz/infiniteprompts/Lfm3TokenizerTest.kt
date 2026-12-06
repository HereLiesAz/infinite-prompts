package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Ids and decoded text must equal Hugging Face `tokenizers` for the pinned tokenizer (scripts/tokenizer_golden.py). */
class Lfm3TokenizerTest {
    private val tokenizer = Lfm3Tokenizer(
        File("../vendor/lfm3/tokenizer.json").listFiles { f -> f.name.endsWith(".part") }!!.sortedBy { it.name }.joinToString("") { it.readText() },
    )
    private fun golden(name: String) = Json.parseToJsonElement(File("../tests/fixtures/$name").readText()).jsonArray.map { it.jsonObject }

    @Test fun encodingMatchesHuggingFaceIdForId() {
        for (case in golden("tokenizer-golden.json")) {
            val text = case.getValue("text").jsonPrimitive.content
            assertEquals(case.getValue("ids").jsonArray.map { it.jsonPrimitive.int }, tokenizer.encode(text), text)
        }
    }

    @Test fun decodingMatchesHuggingFaceAndRoundTrips() {
        for (case in golden("tokenizer-decode-golden.json")) {
            assertEquals(case.getValue("text").jsonPrimitive.content, tokenizer.decode(case.getValue("ids").jsonArray.map { it.jsonPrimitive.int }))
        }
        val text = "Round trip: naïve 日本語 😀\nend."
        assertEquals(text, tokenizer.decode(tokenizer.encode(text)))
    }

    @Test fun specialTokenIdsMatchTheModelConfig() {
        assertEquals(49019, tokenizer.idOf("<|im_end|>"))
        assertEquals(49013, tokenizer.idOf("<|startoftext|>"))
    }
}

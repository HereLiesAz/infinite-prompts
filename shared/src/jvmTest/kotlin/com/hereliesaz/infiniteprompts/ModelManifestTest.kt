package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

class ModelManifestTest {
    private val text = File("../vendor/lfm3/manifest.json").readText()

    /** Replace the value at [path] (object keys and array indexes) in the committed manifest. */
    private fun mutate(vararg path: Any, value: JsonElement): String {
        fun walk(node: JsonElement, rest: List<Any>): JsonElement {
            if (rest.isEmpty()) return value
            val key = rest.first()
            return when (node) {
                is JsonObject -> JsonObject(node + (key as String to walk(node.getValue(key), rest.drop(1))))
                is JsonArray -> JsonArray(node.mapIndexed { i, e -> if (i == key) walk(e, rest.drop(1)) else e })
                else -> error("bad path")
            }
        }
        return walk(Json.parseToJsonElement(text), path.toList()).toString()
    }

    @Test fun acceptsTheCommittedManifest() {
        val entries = ModelManifest.parse(text)
        assertEquals(ModelManifest.FILES, entries.map { it.name }.toSet())
        assertEquals(18, entries.first { it.name == ModelManifest.WEIGHTS }.chunks.size)
    }

    @Test fun rejectsWrongRevisionFileSetAndWeights() {
        assertFailsWith<IllegalArgumentException> { ModelManifest.parse(mutate("revision", value = JsonPrimitive("0".repeat(40)))) }
        val files = Json.parseToJsonElement(text).jsonObject.getValue("files").jsonObject
        assertFailsWith<IllegalArgumentException> { ModelManifest.parse(mutate("files", value = JsonObject(files + ("extra" to JsonObject(emptyMap()))))) }
        assertFailsWith<IllegalArgumentException> { ModelManifest.parse(mutate("files", ModelManifest.WEIGHTS, "sha256", value = JsonPrimitive("f".repeat(64)))) }
        assertFailsWith<IllegalArgumentException> { ModelManifest.parse(mutate("files", "config.json", "chunks", 0, "name", value = JsonPrimitive("../x.part"))) }
    }

    @Test fun rejectsMalformedInputWithTheSameExceptionType() {
        for (bad in listOf("not json", "[]", "{}", mutate("files", ModelManifest.WEIGHTS, "chunks", value = JsonNull), mutate("files", "config.json", "chunks", value = JsonArray(emptyList()))))
            assertFailsWith<IllegalArgumentException>(bad.take(30)) { ModelManifest.parse(bad) }
    }

    @Test fun chunkUrlsAreImmutableCommitUrls() {
        val url = ModelManifest.chunkUrl("onnx/model_q4f16.onnx_data", "0003.part")
        assertEquals("https://raw.githubusercontent.com/HereLiesAz/infinite-prompts/375798a943382a73ee468d32aa94c67699332544/vendor/lfm3/onnx/model_q4f16.onnx_data/0003.part", url)
        assertEquals(40, ModelManifest.SOURCE_COMMIT.length)
    }
}

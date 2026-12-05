package com.hereliesaz.infiniteprompts

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ModelManifestTest {
    private val text = File("../../vendor/lfm3/manifest.json").readText()

    @Test fun acceptsTheCommittedManifest() {
        val entries = ModelManifest.parse(text)
        assertEquals(ModelManifest.FILES, entries.map { it.name }.toSet())
        assertEquals(18, entries.first { it.name == ModelManifest.WEIGHTS }.chunks.size)
    }

    @Test fun rejectsWrongRevisionFileSetAndWeights() {
        fun mutate(change: (JSONObject) -> Unit) = JSONObject(text).also(change).toString()
        assertThrows(IllegalArgumentException::class.java) { ModelManifest.parse(mutate { it.put("revision", "0".repeat(40)) }) }
        assertThrows(IllegalArgumentException::class.java) { ModelManifest.parse(mutate { it.getJSONObject("files").put("extra", JSONObject()) }) }
        assertThrows(IllegalArgumentException::class.java) { ModelManifest.parse(mutate { it.getJSONObject("files").getJSONObject(ModelManifest.WEIGHTS).put("sha256", "f".repeat(64)) }) }
        assertThrows(IllegalArgumentException::class.java) { ModelManifest.parse(mutate { it.getJSONObject("files").getJSONObject("config.json").getJSONArray("chunks").getJSONObject(0).put("name", "../x.part") }) }
    }

    @Test fun chunkUrlsAreImmutableCommitUrls() {
        val url = ModelManifest.chunkUrl("onnx/model_q4f16.onnx_data", "0003.part")
        assertEquals("https://raw.githubusercontent.com/HereLiesAz/infinite-prompts/${ModelManifest.SOURCE_COMMIT}/vendor/lfm3/onnx/model_q4f16.onnx_data/0003.part", url)
        assertEquals(40, ModelManifest.SOURCE_COMMIT.length)
    }
}

package com.hereliesaz.infiniteprompts

import org.json.JSONObject

/**
 * The pinned LFM3 checkpoint: the same revision, file set and upstream weight digest that
 * scripts/model.py enforces. Chunks are ordinary Git blobs fetched from one immutable commit and
 * verified individually, then as a whole file.
 */
object ModelManifest {
    const val REPO = "daveycodez/LFM3-1.7B-Web-ONNX"
    const val REVISION = "9cda8fa27706d239b9c58f53a867d398e313b961"
    const val MODEL_ID = "lfm3-9cda8fa"
    const val WEIGHTS = "onnx/model_q4f16.onnx_data"
    const val WEIGHT_SIZE = 900_061_184L
    const val WEIGHT_SHA = "22f799fde85e925c979a44e3a7323801095c5cc378a20c66bfc81d15ac7bf79e"
    /** infinite-prompts commit that holds vendor/lfm3 (375798a). A full SHA, so the bytes can never change under us. */
    const val SOURCE_COMMIT = "375798a943382a73ee468d32aa94c67699332544"
    val FILES = setOf(
        "LICENSE", "README.md", "config.json", "generation_config.json", "chat_template.jinja",
        "special_tokens_map.json", "tokenizer.json", "tokenizer_config.json", "onnx/model_q4f16.onnx", WEIGHTS,
    )
    private val HEX = Regex("^[0-9a-f]{64}$")
    private val CHUNK_NAME = Regex("^[0-9]{4}\\.part$")

    data class Chunk(val name: String, val size: Long, val sha256: String)
    data class Entry(val name: String, val size: Long, val sha256: String, val chunks: List<Chunk>)

    fun chunkUrl(file: String, chunk: String) =
        "https://raw.githubusercontent.com/HereLiesAz/infinite-prompts/$SOURCE_COMMIT/vendor/lfm3/$file/$chunk"

    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/HereLiesAz/infinite-prompts/$SOURCE_COMMIT/vendor/lfm3/manifest.json"

    /** Parse and require the exact approved revision, file set, weight checksum and well-formed ordered chunks. */
    fun parse(text: String): List<Entry> {
        val root = JSONObject(text)
        require(root.getString("repo") == REPO && root.getString("revision") == REVISION) { "Unexpected model revision" }
        val files = root.getJSONObject("files")
        val names = files.keys().asSequence().toSet()
        require(names == FILES) { "Unexpected model file set" }
        val entries = FILES.sorted().map { name ->
            val f = files.getJSONObject(name)
            val list = f.getJSONArray("chunks")
            val chunks = (0 until list.length()).map { i ->
                val c = list.getJSONObject(i)
                val chunk = Chunk(c.getString("name"), c.getLong("size"), c.getString("sha256"))
                require(chunk.name == "%04d.part".format(i) && CHUNK_NAME.matches(chunk.name)) { "Unexpected chunk order in $name" }
                require(HEX.matches(chunk.sha256) && chunk.size > 0) { "Invalid chunk in $name" }
                chunk
            }
            val entry = Entry(name, f.getLong("size"), f.getString("sha256"), chunks)
            require(chunks.isNotEmpty() && chunks.sumOf { it.size } == entry.size && HEX.matches(entry.sha256)) { "Inconsistent sizes for $name" }
            entry
        }
        val weights = entries.first { it.name == WEIGHTS }
        require(weights.size == WEIGHT_SIZE && weights.sha256 == WEIGHT_SHA) { "Upstream weights checksum or length differs" }
        return entries
    }
}

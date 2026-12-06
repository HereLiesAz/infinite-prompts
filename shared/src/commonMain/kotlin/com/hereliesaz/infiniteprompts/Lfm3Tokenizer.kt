package com.hereliesaz.infiniteprompts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The pinned LFM3 tokenizer (tokenizer.json from the pinned revision): byte-level BPE with the model's split
 * regex and added tokens matched literally. Android has no official Kotlin tokenizer, so this is a port, checked
 * id-for-id against Hugging Face `tokenizers` by tests/fixtures/tokenizer-golden.json.
 */
class Lfm3Tokenizer(tokenizerJson: String) {
    private val vocab = HashMap<String, Int>()
    private val ranks = HashMap<Pair<String, String>, Int>()
    private val idToToken = HashMap<Int, String>()
    private val added = ArrayList<Pair<String, Int>>()
    private val specialIds = HashSet<Int>()
    private val split: Regex
    private val cache = HashMap<String, List<Int>>()

    init {
        val root = Json.parseToJsonElement(tokenizerJson).jsonObject
        val model = root.getValue("model").jsonObject
        for ((token, id) in model.getValue("vocab").jsonObject) { vocab[token] = id.jsonPrimitive.int; idToToken[id.jsonPrimitive.int] = token }
        model.getValue("merges").jsonArray.forEachIndexed { rank, pair ->
            val p = (pair as JsonArray)
            ranks[p[0].jsonPrimitive.content to p[1].jsonPrimitive.content] = rank
        }
        for (a in root.getValue("added_tokens").jsonArray) {
            val o = a as JsonObject
            val id = o.getValue("id").jsonPrimitive.int
            val content = o.getValue("content").jsonPrimitive.content
            added.add(content to id); idToToken[id] = content
            if (o.getValue("special").jsonPrimitive.content == "true") specialIds.add(id)
        }
        added.sortByDescending { it.first.length }
        val splitter = root.getValue("pre_tokenizer").jsonObject.getValue("pretokenizers").jsonArray[0].jsonObject
        split = Regex(unicodeWhitespace(splitter.getValue("pattern").jsonObject.getValue("Regex").jsonPrimitive.content))
    }

    companion object {
        /** HF tokenizers' `\s` is Unicode White_Space; the JVM's is ASCII-only. Widen it so ids match. */
        private const val EXTRA_SPACE = "\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000"
        internal fun unicodeWhitespace(pattern: String): String {
            val negated = "\u0001"
            return pattern.replace("[^\\s", negated).replace("\\s", "[\\s$EXTRA_SPACE]").replace(negated, "[^\\s$EXTRA_SPACE")
        }
        /** GPT-2's reversible byte to printable-character map. */
        private val byteToChar: Map<Int, Char> = run {
            val keep = ((33..126) + (161..172) + (174..255)).toMutableList()
            val chars = keep.toMutableList()
            var n = 0
            val map = HashMap<Int, Char>()
            for (b in 0..255) if (b !in keep) { keep.add(b); chars.add(256 + n); n++ }
            for (i in keep.indices) map[keep[i]] = chars[i].toChar()
            map
        }
        private val charToByte: Map<Char, Int> = byteToChar.entries.associate { it.value to it.key }
    }

    /** Encode [text]; added tokens such as `<|im_start|>` are matched literally, the rest goes through BPE. */
    fun encode(text: String): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        var plainStart = 0
        while (i < text.length) {
            val hit = added.firstOrNull { text.startsWith(it.first, i) }
            if (hit != null) {
                if (plainStart < i) out.addAll(bpe(text.substring(plainStart, i)))
                out.add(hit.second)
                i += hit.first.length; plainStart = i
            } else i++
        }
        if (plainStart < text.length) out.addAll(bpe(text.substring(plainStart)))
        return out
    }

    private fun bpe(text: String): List<Int> {
        val ids = ArrayList<Int>()
        for (match in split.findAll(text)) {
            val piece = match.value
            val mapped = piece.encodeToByteArray().joinToString("") { byteToChar.getValue(it.toInt() and 0xFF).toString() }
            ids.addAll(cache.getOrPut(mapped) { merge(mapped) })
        }
        return ids
    }

    private fun merge(word: String): List<Int> {
        vocab[word]?.let { return listOf(it) } // ignore_merges: a whole pre-token already in the vocabulary is final
        var parts = word.map { it.toString() }
        while (parts.size > 1) {
            var best = Int.MAX_VALUE
            var at = -1
            for (k in 0 until parts.size - 1) {
                val r = ranks[parts[k] to parts[k + 1]] ?: continue
                if (r < best) { best = r; at = k }
            }
            if (at < 0) break
            parts = parts.subList(0, at) + (parts[at] + parts[at + 1]) + parts.subList(at + 2, parts.size)
        }
        return parts.map { vocab.getValue(it) }
    }

    /** Decode ids to text; [skipSpecial] drops special tokens such as `<|im_end|>`. */
    fun decode(ids: List<Int>, skipSpecial: Boolean = true): String {
        val bytes = ArrayList<Byte>()
        val sb = StringBuilder()
        fun flush() { if (bytes.isNotEmpty()) { sb.append(bytes.toByteArray().decodeToString()); bytes.clear() } }
        for (id in ids) {
            val token = idToToken[id] ?: continue
            if (id in specialIds) { if (!skipSpecial) { flush(); sb.append(token) }; continue }
            if (added.any { it.second == id }) { flush(); sb.append(token); continue }
            for (c in token) bytes.add((charToByte[c] ?: continue).toByte())
        }
        flush()
        return sb.toString()
    }

    fun idOf(token: String): Int = checkNotNull(added.firstOrNull { it.first == token }?.second ?: vocab[token]) { "Unknown token $token" }
}

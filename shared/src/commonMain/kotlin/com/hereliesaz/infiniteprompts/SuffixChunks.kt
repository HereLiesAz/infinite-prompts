package com.hereliesaz.infiniteprompts

/**
 * Saved pieces of the style suffix, shown as chips so one part can be included and another left out. A chunk is just
 * text: tapping it adds it to the suffix or takes it out of it. The suffix box stays the source of truth; nothing here
 * sends or decides what is sent.
 */
object SuffixChunks {
    /** The standard suffix split at its natural joints; joined with spaces they are exactly [Grammar.SUFFIX]. */
    val DEFAULTS = listOf("Monochromatic,", "minimalistic dark dramatic lighting,", "nearly silhouetted", "with an emotionally charged composition.")

    const val MAX = 40
    const val MAX_LENGTH = 200

    fun included(suffix: String, chunk: String) = chunk.isNotEmpty() && suffix.contains(chunk)

    /** Takes [chunk] out of [suffix] if it is in it, else adds it at the end. Whitespace is tidied either way. */
    fun toggle(suffix: String, chunk: String): String {
        val next = if (included(suffix, chunk)) suffix.replaceFirst(chunk, "") else "$suffix $chunk"
        return next.trim().replace(Regex("\\s{2,}"), " ")
    }

    /** A chunk worth saving: trimmed, not blank, not too long, not already saved. */
    fun add(saved: List<String>, text: String): List<String> {
        val clean = text.trim().replace(Regex("\\s{2,}"), " ")
        if (clean.isEmpty() || clean.length > MAX_LENGTH || clean in saved) return saved
        return (saved + clean).takeLast(MAX)
    }

    /** Remove a saved chip, without changing the separately authored suffix. */
    fun remove(saved: List<String>, chunk: String) = saved.filter { it != chunk }

    /** Move the named chip to its final index; stale names and out-of-range destinations are no-ops. */
    fun move(saved: List<String>, chunk: String, toIndex: Int): List<String> {
        val from = saved.indexOf(chunk)
        if (from < 0 || toIndex !in saved.indices || from == toIndex) return saved
        return saved.toMutableList().apply { add(toIndex, removeAt(from)) }
    }
}

package com.hereliesaz.infiniteprompts

/**
 * JavaScript's `String.prototype.trim` whitespace set, not Kotlin's. They differ (U+FEFF trims in JS only;
 * U+001C..U+001F trim in Kotlin only), and the stored data and golden packets come from the JS clients.
 */
internal object JsText {
    private fun ws(c: Char) = c == ' ' || c in '\t'..'\r' || c == ' ' || c == ' ' || c in ' '..' ' ||
        c == ' ' || c == ' ' || c == ' ' || c == ' ' || c == '　' || c == '﻿'

    fun trim(s: String): String = s.trim(::ws)
    fun isBlank(s: String): Boolean = s.all(::ws)
}

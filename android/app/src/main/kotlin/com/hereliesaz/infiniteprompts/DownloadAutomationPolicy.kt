package com.hereliesaz.infiniteprompts

/** Pure guards shared by the Gecko automation host and its unit tests. */
object DownloadAutomationPolicy {
    fun connectionAllowed(
        sessionMatches: Boolean,
        topLevel: Boolean,
        providerSelected: Boolean,
        httpsOriginAllowed: Boolean,
        providerHostAllowed: Boolean,
    ): Boolean = sessionMatches && topLevel && providerSelected && httpsOriginAllowed && providerHostAllowed

    fun messageAllowed(
        currentPort: Boolean,
        sessionMatches: Boolean,
        epochMatches: Boolean,
        providerMatches: Boolean,
        originMatches: Boolean,
        providerHostAllowed: Boolean,
    ): Boolean = currentPort && sessionMatches && epochMatches && providerMatches && originMatches && providerHostAllowed

    fun validSequence(current: Int, next: Long, maximum: Int): Boolean =
        next > current.toLong() && next in 1..maximum.toLong()

    fun requestMatches(expected: String?, received: String?): Boolean =
        !expected.isNullOrBlank() && expected == received

    fun validBatchSize(size: Int, maximum: Int): Boolean = size in 1..maximum

    fun withinWindow(startNanos: Long?, nowNanos: Long, maximumNanos: Long): Boolean {
        val start = startNanos ?: return false
        val elapsed = nowNanos - start
        return elapsed in 0..maximumNanos
    }

}

package com.hereliesaz.infiniteprompts

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [ChatTransport] over the platform's HTTPS client. Bounded in time and size; no cookies, keys or redirects. */
object HttpChatTransport : ChatTransport {
    private const val MAX_REPLY = 512 * 1024

    override suspend fun post(url: String, body: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "HTTPS only" }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val reply = stream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(out.size() + n <= MAX_REPLY) { "reply too large" }
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8")
            }.orEmpty()
            code to reply
        } finally {
            connection.disconnect()
        }
    }
}

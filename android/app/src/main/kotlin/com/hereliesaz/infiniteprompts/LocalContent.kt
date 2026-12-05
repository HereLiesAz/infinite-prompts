package com.hereliesaz.infiniteprompts

import android.content.res.AssetManager
import android.webkit.WebResourceResponse
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Serves the overlay's origin: bundled site files from assets/web and the verified model from app storage.
 * One secure HTTPS origin, so WebGPU, module workers and same-origin fetches behave as on the published site.
 */
class LocalContent(private val assets: AssetManager, private val modelRoot: File) {
    companion object {
        const val HOST = "appassets.androidplatform.net"
        const val ORIGIN = "https://$HOST"
        const val START = "$ORIGIN/index.html"

        fun mime(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "html" -> "text/html"
            "js", "mjs" -> "text/javascript"
            "css" -> "text/css"
            "json", "webmanifest" -> "application/json"
            "wasm" -> "application/wasm"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jinja", "md", "txt" -> "text/plain"
            else -> "application/octet-stream"
        }

        /** Reject traversal and anything that is not a plain relative path. */
        fun safe(path: String): Boolean =
            path.isNotEmpty() && !path.startsWith("/") && !path.contains('\\') && !path.contains('\u0000') &&
                path.split('/').none { it == ".." || it == "." || it.isEmpty() }
    }

    fun open(path: String): WebResourceResponse? {
        val relative = path.removePrefix("/").ifEmpty { "index.html" }
        if (!safe(relative)) return null
        val stream: InputStream = try {
            if (relative.startsWith("models/")) {
                val file = File(modelRoot, relative.removePrefix("models/")).canonicalFile
                if (!file.path.startsWith(modelRoot.canonicalPath + File.separator) || !file.isFile) return null
                file.inputStream()
            } else assets.open("web/$relative")
        } catch (_: FileNotFoundException) {
            return null
        } catch (_: java.io.IOException) {
            return null
        }
        return WebResourceResponse(mime(relative), "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), stream)
    }
}

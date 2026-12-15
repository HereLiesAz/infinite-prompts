package com.hereliesaz.infiniteprompts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Private, origin-keyed bookmark artwork cache. No browser cookies, bookmarked page query strings or fragments,
 * arbitrary page paths, third-party favicon service or new native messaging capability.
 *
 * WebView can supply its decoded favicon. Gecko has no corresponding page-icon delegate,
 * so use the site's own public favicon and, if necessary, its root document's same-origin
 * icon links. Invalid, unavailable and unsupported icons keep the last successful image
 * (or the monogram). Disk entries are disposable and are refreshed only after a page load.
 */
internal class BookmarkIcons(context: Context) {
    private val directory = File(context.cacheDir, "bookmark-icons")
    // Accessed on the UI thread; independent origins can fetch concurrently.
    private val locks = mutableMapOf<String, Mutex>()
    private val attempted = mutableSetOf<String>()
    private val refreshed = mutableMapOf<String, Long>()
    private val _icons = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val icons: StateFlow<Map<String, Bitmap>> = _icons

    companion object {
        private const val MAX_BYTES = 512 * 1024
        private const val MAX_DIMENSION = 1024
        private const val ICON_SIZE = 64

        /** HTTPS origin, without credentials, page paths or query parameters. */
        internal fun origin(url: String?): String? = runCatching {
            val uri = URI(url ?: return null)
            val host = uri.host?.lowercase() ?: return null
            if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return null
            URI("https", null, host, -1, null, null, null).toASCIIString()
        }.getOrNull()

        /** Resolve only a same-origin HTTPS icon resource; no cross-site requests or credentials. */
        internal fun iconUrl(site: String, href: String): String? = runCatching {
            val resolved = URI("$site/").resolve(href.replace("&amp;", "&"))
            resolved.toASCIIString().takeIf { origin(it) == site && resolved.rawUserInfo == null }
        }.getOrNull()

        /** Parse public root-document link tags; attribute order, quoting and case do not matter. */
        internal fun declaredIcons(site: String, html: String): List<String> {
            val tags = Regex("""(?is)<link\b[^>]*>""")
            val attributes = Regex("""(?is)([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>]+))""")
            return tags.findAll(html).mapNotNull { tag ->
                val attrs = attributes.findAll(tag.value).associate {
                    it.groupValues[1].lowercase() to (it.groups[2]?.value ?: it.groups[3]?.value ?: it.groupValues[4])
                }
                val rel = attrs["rel"]?.lowercase()?.split(Regex("\\s+")).orEmpty()
                if (rel.none { it == "icon" || it == "apple-touch-icon" }) null
                else attrs["href"]?.let { iconUrl(site, it) }
            }.distinct().take(8).toList()
        }
    }

    /**
     * Use the cached result unless this is a new successful page load. A failed refresh never
     * erases a good icon. Serializing loads per origin prevents older results overwriting newer ones.
     * Call from the UI thread; decoding and network I/O run on Dispatchers.IO.
     */
    suspend fun load(url: String, refresh: Boolean = false, browserIcon: Bitmap? = null, loadSequence: Long? = null) {
        val site = origin(url) ?: return
        locks.getOrPut(site) { Mutex() }.withLock {
            if (!refresh && site in attempted) return
            if (refresh && loadSequence != null && (refreshed[site] ?: Long.MIN_VALUE) >= loadSequence) return
            val result = withContext(Dispatchers.IO) {
                val key = MessageDigest.getInstance("SHA-256").digest(site.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
                val file = File(directory, "$key.png")
                val old = runCatching { if (file.isFile && file.length() in 1L..MAX_BYTES.toLong()) decode(file.readBytes()) else null }.getOrNull()
                val image = if (!refresh && old != null) old else {
                    val fresh = browserIcon?.let { runCatching { thumbnail(it) }.getOrNull() }
                        ?: runCatching { fetchIcon(site) }.getOrNull()
                    if (fresh != null) runCatching {
                        directory.mkdirs()
                        val temporary = File(directory, "$key.tmp")
                        val written = temporary.outputStream().use { fresh.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        if (written) temporary.renameTo(file) else temporary.delete()
                    }
                    fresh ?: old
                }
                image
            }
            attempted += site
            if (refresh && loadSequence != null) refreshed[site] = loadSequence
            if (result != null) _icons.value = _icons.value + (site to result)
        }
    }

    private fun fetchIcon(site: String): Bitmap? {
        // Standard favicon first; on sites without one, look for their declared icon.
        get("$site/favicon.ico", site)?.let(::decode)?.let { return it }
        val html = get("$site/", site)?.toString(Charsets.UTF_8) ?: return null
        for (candidate in declaredIcons(site, html)) {
            get(candidate, site)?.let(::decode)?.let { return it }
        }
        return null
    }

    /** Bounded anonymous HTTPS GET; redirects must remain on the same origin. */
    private fun get(url: String, site: String): ByteArray? = runCatching {
        var address = url
        repeat(3) {
            if (origin(address) != site) return null
            val connection = URI(address).toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.useCaches = false
                connection.setRequestProperty("Cookie", "")
                connection.setRequestProperty("Authorization", "")
                val code = connection.responseCode
                if (code in 300..399) {
                    val next = connection.getHeaderField("Location") ?: return null
                    address = URI(address).resolve(next).toASCIIString()
                } else {
                    if (code != 200 || connection.contentLengthLong > MAX_BYTES) return null
                    return connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > MAX_BYTES) return null
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        null
    }.getOrNull()

    private fun thumbnail(bitmap: Bitmap): Bitmap {
        val scale = ICON_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height)
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
    }

    /** Decode bounded raster content; ICO files can contain ordinary PNG images. */
    private fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.size !in 1..MAX_BYTES) return null
        fun raster(data: ByteArray): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, options)
            if (options.outWidth !in 1..MAX_DIMENSION || options.outHeight !in 1..MAX_DIMENSION) return null
            return BitmapFactory.decodeByteArray(data, 0, data.size)?.let(::thumbnail)
        }
        raster(bytes)?.let { return it }
        // An ICO directory has 16-byte entries; prefer the largest decodable PNG entry.
        if (bytes.size < 6 || bytes[0] != 0.toByte() || bytes[1] != 0.toByte() || bytes[2] != 1.toByte() || bytes[3] != 0.toByte()) return null
        fun u16(i: Int) = (bytes[i].toInt() and 255) or ((bytes[i + 1].toInt() and 255) shl 8)
        fun u32(i: Int) = (0..3).sumOf { (bytes[i + it].toLong() and 255) shl (8 * it) }
        val count = u16(4).coerceAtMost((bytes.size - 6) / 16)
        for (i in (0 until count).sortedByDescending { val w = bytes[6 + 16 * it].toInt() and 255; if (w == 0) 256 else w }) {
            val entry = 6 + 16 * i
            val size = u32(entry + 8)
            val offset = u32(entry + 12)
            if (size > 0 && offset >= 0 && offset + size <= bytes.size) {
                raster(bytes.copyOfRange(offset.toInt(), (offset + size).toInt()))?.let { return it }
            }
        }
        return null
    }
}

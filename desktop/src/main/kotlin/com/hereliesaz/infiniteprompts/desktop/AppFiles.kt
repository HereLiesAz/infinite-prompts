package com.hereliesaz.infiniteprompts.desktop

import com.hereliesaz.infiniteprompts.DownloadRules
import com.hereliesaz.infiniteprompts.KeyValueStore
import com.hereliesaz.infiniteprompts.Providers
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Where the app keeps its data (preferences, the browser's profile, the downloaded Chromium runtime), per operating system. */
object AppDirs {
    const val NAME = "InfinitePrompts"

    fun dataDir(os: String, env: Map<String, String>, home: String): File = when {
        os.startsWith("Windows", ignoreCase = true) -> File(env["APPDATA"]?.takeIf { it.isNotBlank() } ?: "$home/AppData/Roaming", NAME)
        os.startsWith("Mac", ignoreCase = true) -> File(home, "Library/Application Support/$NAME")
        else -> File(env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "infinite-prompts")
    }

    fun current(): File = dataDir(System.getProperty("os.name") ?: "", System.getenv(), System.getProperty("user.home"))
}

/**
 * The app's state under the PWA's `otherwise.*` keys, in one JSON file. A write goes to a temporary file and is moved
 * into place, so a crash never leaves half a file; an unreadable file is kept as `.bad` and the app starts empty.
 */
class FilePreferencesStore(private val file: File) : KeyValueStore {
    private val values = LinkedHashMap<String, String>()

    init {
        if (file.isFile) {
            try {
                (Json.parseToJsonElement(file.readText()) as JsonObject).forEach { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.let { values[k] = it.content } }
            } catch (_: Exception) {
                runCatching { Files.move(file.toPath(), File(file.path + ".bad").toPath(), StandardCopyOption.REPLACE_EXISTING) }
                values.clear()
            }
        }
    }

    @Synchronized override fun get(key: String): String? = values[key]

    @Synchronized override fun put(key: String, value: String) {
        values[key] = value
        file.absoluteFile.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JsonObject(values.mapValues { JsonPrimitive(it.value) }).toString())
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

/** What the browser may save: images only, only while the workspace is authorized, only from HTTPS, never over an existing file. */
object DownloadPolicy {
    fun isImage(mime: String?, name: String) = DownloadRules.isImage(mime, name)

    /** The page's own download may be a `blob:https://` object URL; any other scheme is refused. */
    /** Chromium's own download ids restart at 1 on every launch, so a saved record needs an id that cannot repeat. */
    fun newRecordId(): String = "dl-${java.util.UUID.randomUUID()}"

    private fun secure(url: String) = url.startsWith("https://") || url.startsWith("blob:https://")

    fun accept(authorized: Boolean, url: String, mime: String?, name: String) = authorized && secure(url) && isImage(mime, name)

    /** A file name with no path parts, no control or reserved characters, never empty and never hidden. */
    fun safeName(suggested: String): String {
        val base = suggested.substringAfterLast('/').substringAfterLast('\\')
            .map { if (it < ' ' || it in "<>:\"|?*") '_' else it }.joinToString("").trim().trimStart('.').take(120)
        val stem = base.substringBeforeLast('.', base).trimEnd('.', ' ').uppercase()
        val reserved = stem in setOf("CON", "PRN", "AUX", "NUL") || Regex("(COM|LPT)[1-9]").matches(stem)
        return if (base.isEmpty() || reserved) "image" + (if ('.' in base) "." + base.substringAfterLast('.') else "") else base.trimEnd('.', ' ').ifEmpty { "image" }
    }

    /** `name.png`, then `name (1).png`, `name (2).png` ... the first that does not exist in [dir]. */
    fun uniqueFile(dir: File, suggested: String, taken: Set<File> = emptySet()): File {
        val name = safeName(suggested)
        val stem = name.substringBeforeLast('.', name)
        val ext = if ('.' in name) "." + name.substringAfterLast('.') else ""
        var n = 0
        while (true) {
            val candidate = File(dir, if (n == 0) name else "$stem ($n)$ext")
            // [taken]: downloads still in progress have a target but no file yet.
            if (!candidate.exists() && candidate !in taken) return candidate
            n++
        }
    }
}

/** What the embedded browser may navigate to. */
object NavigationPolicy {
    /** The page itself: HTTPS, or the blank page used when closing. Frames inside it may also use inert local schemes. */
    fun allows(url: String, mainFrame: Boolean) = Providers.navigable(url) || url == "about:blank" ||
        (!mainFrame && listOf("about:", "data:", "blob:https://").any(url::startsWith))

    /** Sign-in scripts often open an empty window first and navigate it, which [allows] then governs. */
    fun allowsPopup(url: String) = url.isEmpty() || url == "about:blank" || Providers.navigable(url)
}

/** `https://host` for a page address, or null when it is not HTTPS on the default port (such a page is never a provider origin). */
fun originOf(url: String?): String? {
    if (url == null || !url.startsWith("https://")) return null
    val authority = url.substringAfter("https://").substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
    if ('@' in authority) return null
    val port = authority.substringAfter(':', "")
    if (port.isNotEmpty() && port != "443") return null
    return "https://" + authority.substringBefore(':')
}

package com.hereliesaz.infiniteprompts

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads, verifies and assembles the pinned model into app storage, then marks it complete.
 * Mirrors scripts/model.py: every chunk is checked in order, then the whole file, and no corrupt
 * output is ever left in place. Interrupted installs resume at the first unfinished chunk.
 */
class ModelStore(
    private val root: File,
    private val fetch: (String) -> InputStream = ::httpOpen,
) {
    private val directory get() = File(root, ModelManifest.MODEL_ID)
    private val marker get() = File(directory, ".verified")

    fun installed(): Boolean = runCatching { marker.isFile && marker.readText().trim() == ModelManifest.REVISION }.getOrDefault(false)

    /** A verified model file; only meaningful once [installed]. */
    fun file(name: String): File = File(directory, name)

    /** @param progress receives a human-readable status; return normally to continue. */
    fun install(progress: (String) -> Unit) {
        installEntries(ModelManifest.parse(fetch(ModelManifest.MANIFEST_URL).use { String(it.readBytes(), Charsets.UTF_8) }), progress)
    }

    /** Separated from [install] so tests can exercise verification and resume with small synthetic entries. */
    internal fun installEntries(entries: List<ModelManifest.Entry>, progress: (String) -> Unit) {
        directory.mkdirs()
        marker.delete()
        val total = entries.sumOf { it.size }
        var done = 0L
        for (entry in entries) {
            val target = File(directory, entry.name)
            if (target.isFile && target.length() == entry.size && sha256(target) == entry.sha256) {
                done += entry.size
                continue
            }
            done += assemble(entry, target) { delta ->
                progress("Local model: ${(done + delta) * 100 / total}% (${entry.name})")
            }
        }
        marker.writeText(ModelManifest.REVISION)
        progress("Local model verified and ready.")
    }

    private fun assemble(entry: ModelManifest.Entry, target: File, report: (Long) -> Unit): Long {
        target.parentFile!!.mkdirs()
        val part = File(target.path + ".part")
        // Keep only the whole chunks already appended: the longest prefix that fits the partial length.
        var resumeAt = 0
        var kept = 0L
        for (chunk in entry.chunks) {
            if (kept + chunk.size > part.length()) break
            kept += chunk.size
            resumeAt++
        }
        if (part.exists()) java.io.RandomAccessFile(part, "rw").use { it.setLength(kept) }
        val whole = MessageDigest.getInstance("SHA-256")
        if (kept > 0) {
            // Re-verify every retained chunk, not just the whole file at the end: a bad prefix restarts at once.
            val intact = part.inputStream().use { stream ->
                entry.chunks.take(resumeAt).all { chunk ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(1 shl 16)
                    var left = chunk.size
                    while (left > 0) {
                        val n = stream.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                        if (n < 0) return@all false
                        digest.update(buffer, 0, n); whole.update(buffer, 0, n); left -= n
                    }
                    hex(digest.digest()) == chunk.sha256
                }
            }
            if (!intact) { part.delete(); return assemble(entry, target, report) }
        }
        var size = kept
        for (chunk in entry.chunks.drop(resumeAt)) {
            val temp = File(target.path + ".chunk")
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            fetch(ModelManifest.chunkUrl(entry.name, chunk.name)).use { input ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        received += n
                        if (received > chunk.size) throw IOException("Chunk ${chunk.name} of ${entry.name} is longer than its manifest")
                        report(size + received)
                    }
                }
            }
            if (received != chunk.size || hex(digest.digest()) != chunk.sha256) {
                temp.delete()
                throw IOException("Chunk ${chunk.name} of ${entry.name} failed verification")
            }
            // Append the verified chunk; the whole-file digest is fed the same bytes in the same order.
            temp.inputStream().use { input ->
                java.io.FileOutputStream(part, true).use { out ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        whole.update(buffer, 0, n)
                    }
                }
            }
            temp.delete()
            size += chunk.size
        }
        if (size != entry.size || hex(whole.digest()) != entry.sha256) {
            part.delete()
            throw IOException("${entry.name} failed whole-file verification")
        }
        if (!part.renameTo(target)) throw IOException("Could not place ${entry.name}")
        return entry.size
    }

    private fun pump(stream: InputStream, digest: MessageDigest) {
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) return
            digest.update(buffer, 0, n)
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { pump(it, digest) }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}

private fun httpOpen(url: String): InputStream {
    require(url.startsWith("https://raw.githubusercontent.com/HereLiesAz/infinite-prompts/")) { "Unexpected model source" }
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.instanceFollowRedirects = false
    connection.connectTimeout = 30_000
    connection.readTimeout = 60_000
    if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode} for $url")
    return connection.inputStream
}

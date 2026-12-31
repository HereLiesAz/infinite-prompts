package com.hereliesaz.infiniteprompts

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Saves a provider image to Downloads. Used by both hosts; call off the main thread. */
object ImageSaver {
    private const val MAX_REDIRECTS = 5

    /** Returns the bytes written. A failed copy removes its partial file and throws. */
    fun save(context: Context, name: String, mime: String?, input: InputStream, destinationTree: Uri? = null): Long {
        if (destinationTree != null) {
            val resolver = context.contentResolver
            val parent = DocumentsContract.buildDocumentUriUsingTree(
                destinationTree,
                DocumentsContract.getTreeDocumentId(destinationTree),
            )
            val target = DocumentsContract.createDocument(
                resolver,
                parent,
                mime ?: "application/octet-stream",
                name,
            ) ?: throw IOException("selected download folder did not create a file")
            return try {
                (resolver.openOutputStream(target) ?: throw IOException("no stream")).use { input.copyTo(it) }
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, target) }
                throw e
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                if (mime != null) put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val resolver = context.contentResolver
            val target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("no target")
            return try {
                (resolver.openOutputStream(target) ?: throw IOException("no stream")).use { input.copyTo(it) }
            } catch (e: Exception) {
                runCatching { resolver.delete(target, null, null) }
                throw e
            }
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: throw IOException("no directory")
        val file = uniqueFile(dir, name)
        return try {
            file.outputStream().use { input.copyTo(it) }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    /** A name not already taken in [dir]; the provider's suggested name never overwrites an earlier download. */
    @Synchronized private fun uniqueFile(dir: File, name: String): File {
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        var file = File(dir, name)
        var n = 1
        while (!file.createNewFile()) file = File(dir, "${name.substring(0, dot)}-${n++}${name.substring(dot)}")
        return file
    }

    /**
     * GET [url], following redirects by hand: each hop is HTTPS only and gets only the cookies that belong to its own
     * address, so the provider's session never travels to a redirect target.
     */
    fun open(
        url: String,
        userAgent: String?,
        connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
        cookiesFor: (String) -> String?,
    ): HttpURLConnection {
        var at = URL(url)
        repeat(MAX_REDIRECTS + 1) {
            if (at.protocol != "https") throw IOException("not https")
            val connection = connect(at)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            if (userAgent != null) connection.setRequestProperty("User-Agent", userAgent)
            cookiesFor(at.toString())?.let { connection.setRequestProperty("Cookie", it) }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK) return connection
            val next = connection.getHeaderField("Location")
            connection.disconnect()
            if (code !in setOf(301, 302, 303, 307, 308) || next == null) throw IOException("HTTP $code")
            at = URL(at, next)
        }
        throw IOException("too many redirects")
    }
}

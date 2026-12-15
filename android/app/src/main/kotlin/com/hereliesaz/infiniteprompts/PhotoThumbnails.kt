package com.hereliesaz.infiniteprompts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Imports only a user-selected image. The original stays where it is; a bounded temporary copy
 * is hashed and decoded on the IO dispatcher, then deleted. Only a small app-private preview
 * remains, keyed by the exact bytes, so the same photo cannot earn multiple votes by renaming it.
 * No provider DOM, image URL, cookies, broad media permission or image contents enter learning.
 */
internal class PhotoThumbnails(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.filesDir, "photo-feedback")
    private val digestPattern = Regex("^[0-9a-f]{64}$")

    private companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
        const val PREVIEW_SIZE = 320
        const val MAX_DECODE_SIZE = 640
        val storage = Mutex()
    }

    private fun file(digest: String): File {
        require(digestPattern.matches(digest))
        return File(directory, "$digest.png")
    }

    /** Return the original byte digest after writing a bounded, orientation-corrected preview. */
    suspend fun importPhoto(uri: Uri): String = storage.withLock { withContext(Dispatchers.IO) {
        require(uri.scheme == "content") { "Choose an image from the photo picker." }
        check(directory.isDirectory || directory.mkdirs()) { "Photo feedback storage unavailable." }
        val temp = File.createTempFile("selected-", ".tmp", directory)
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            val input = app.contentResolver.openInputStream(uri) ?: error("Could not open selected image.")
            input.use { stream ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_BYTES) { "Select an image no larger than 64 MiB." }
                        sha.update(buffer, 0, count)
                        out.write(buffer, 0, count)
                    }
                    require(total > 0) { "The image is empty." }
                }
            }
            val digest = sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val target = file(digest)
            if (!target.isFile || BitmapFactory.decodeFile(target.path) == null) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(temp.path, bounds)
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image." }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_DECODE_SIZE) sample *= 2
                val bitmap = BitmapFactory.decodeFile(temp.path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: error("Could not decode selected image.")
                val oriented = orient(bitmap, temp)
                val scale = minOf(1f, PREVIEW_SIZE.toFloat() / maxOf(oriented.width, oriented.height))
                val preview = Bitmap.createScaledBitmap(oriented, (oriented.width * scale).toInt().coerceAtLeast(1),
                    (oriented.height * scale).toInt().coerceAtLeast(1), true)
                val encoded = File.createTempFile("preview-", ".tmp", directory)
                try {
                    check(encoded.outputStream().use { preview.compress(Bitmap.CompressFormat.PNG, 100, it) }) { "Could not save preview." }
                    check(encoded.renameTo(target)) { "Could not save preview." }
                } finally { encoded.delete() }
            }
            digest
        } finally { temp.delete() }
    } }

    private fun orient(bitmap: Bitmap, source: File): Bitmap {
        val orientation = runCatching {
            ExifInterface(source.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** A missing or corrupt preview does not invalidate a user's persisted vote. */
    suspend fun preview(digest: String): Bitmap? = withContext(Dispatchers.IO) {
        if (!digestPattern.matches(digest)) null else BitmapFactory.decodeFile(file(digest).path)
    }

    /** Remove only unreferenced private previews, never the source images; preserve undo previews. */
    suspend fun prune(retained: Set<String>) = storage.withLock { withContext(Dispatchers.IO) {
        directory.listFiles()?.forEach {
            if (it.extension == "png" && digestPattern.matches(it.nameWithoutExtension) && it.nameWithoutExtension !in retained) it.delete()
            else if (it.extension == "tmp") it.delete()
        }
        Unit
    } }
}

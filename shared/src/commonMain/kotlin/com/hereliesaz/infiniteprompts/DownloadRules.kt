package com.hereliesaz.infiniteprompts

/** What counts as an image download, shared by every native client. */
object DownloadRules {
    private val imageName = Regex("\\.(png|jpe?g|webp|avif|gif|bmp|tiff?)$", RegexOption.IGNORE_CASE)

    /** An image needs an image extension in the saved name AND, when the server states one, an image type: neither alone is trusted. */
    fun isImage(mime: String?, name: String) = imageName.containsMatchIn(name) && (mime.isNullOrBlank() || mime.startsWith("image/"))
}

package `in`.caffeinelabs.cassettecat.data.streaming

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import okhttp3.ResponseBody

// Cap decoded dimensions at 1440px to balance display resolution with memory usage.
private const val MAX_PICTURE_BYTES = 15L * 1024 * 1024

/** The picture's bytes, or null when it was cut short or is far larger than any cover, which would run the app out of memory. */
internal fun ResponseBody.pictureBytes(): ByteArray? {
    val bytes = source().let { if (it.request(MAX_PICTURE_BYTES + 1)) null else it.readByteArray() }
    return bytes?.takeIf { contentLength() == -1L || contentLength() == it.size.toLong() }
}

internal fun decodeSampledBitmap(
    bytes: ByteArray,
    maxDimension: Int = 1440,
    config: Bitmap.Config = Bitmap.Config.ARGB_8888
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampledOptions(bounds, maxDimension, config))
}

internal fun decodeSampledBitmap(
    file: File,
    maxDimension: Int = 1440,
    config: Bitmap.Config = Bitmap.Config.ARGB_8888
): Bitmap? {
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    return BitmapFactory.decodeFile(file.absolutePath, sampledOptions(bounds, maxDimension, config))
}

private fun sampledOptions(bounds: BitmapFactory.Options, maxDimension: Int, config: Bitmap.Config): BitmapFactory.Options {
    var sampleSize = 1
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    while (largest / (sampleSize * 2) >= maxDimension) {
        sampleSize *= 2
    }
    return BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = config
    }
}

// A saved picture that no longer opens is removed, so it's downloaded again.
internal fun decodeSavedBitmap(file: File, maxDimension: Int): Bitmap? {
    if (!file.exists()) return null
    return decodeSampledBitmap(file, maxDimension).also { if (it == null) file.delete() }
}

/** Removes the files saved longest ago until the rest fit in [limit] bytes. */
internal fun trimOldest(dir: File, limit: Long) {
    val files = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
    var total = 0L
    files.forEach { file ->
        total += file.length()
        if (total > limit) file.delete()
    }
}

// Written to a file beside it first, so a picture cut off part way is never kept.
internal fun saveWhole(file: File, bytes: ByteArray) {
    runCatching {
        file.parentFile?.mkdirs()
        val part = File.createTempFile(file.name, ".part", file.parentFile)
        try {
            part.writeBytes(bytes)
            part.renameTo(file)
        } finally {
            part.delete()
        }
    }
}

package `in`.caffeinelabs.cassettecat.data.library

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSampledBitmap
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_COVER_DIMENSION = 512
private const val JPEG_QUALITY = 85

// Copies selected covers into app-private storage since picker URIs do not survive process death.
class PlaylistCoverStorage(private val context: Context) {
    private val dir get() = File(context.filesDir, "playlist_covers")

    fun files(): List<File> = dir.listFiles()?.toList().orEmpty()

    suspend fun save(playlistId: String, sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() } ?: return@runCatching null
            val scaled = decodeSampledBitmap(bytes, maxDimension = MAX_COVER_DIMENSION) ?: return@runCatching null
            val file = coverFile(playlistId)
            FileOutputStream(file).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out) }
            file.absolutePath
        }.getOrNull()
    }

    suspend fun restore(playlistId: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val file = coverFile(playlistId)
        FileOutputStream(file).use { it.write(bytes) }
        file.absolutePath
    }

    fun delete(path: String) {
        File(path).delete()
    }

    // Hashed because a restored backup's id could hold a path or characters no file name can. A new name each time, as
    // a cover already shown is remembered by its path.
    private fun coverFile(playlistId: String): File {
        dir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256").digest(playlistId.toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) } + "-${System.currentTimeMillis()}.jpg")
    }
}

package `in`.caffeinelabs.cassettecat.data.playback

import android.content.Context
import `in`.caffeinelabs.cassettecat.data.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

class EmbeddedLyricsLoader(private val context: Context) {
    suspend fun loadFor(song: Song): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(song.contentUri)?.use { input ->
                val header = input.readNBytesCompat(10)
                if (header.size != 10 || header.copyOfRange(0, 3).decodeToString() != "ID3") return@use null

                val version = header[3].toInt() and 0xFF
                if (version !in 3..4) return@use null
                val tagSize = synchSafeInt(header, 6).coerceAtMost(MAX_TAG_BYTES)
                val tag = input.readNBytesCompat(tagSize)
                lyricsFromId3(tag, version, flags = header[5].toInt())
            }
        }.getOrNull()
    }

    private companion object { const val MAX_TAG_BYTES = 4 * 1024 * 1024 }
}

private const val UNSYNCHRONISED = 0x80
private const val EXTENDED_HEADER = 0x40
private const val OLD_FRAME_PACKED = 0xC0
private const val OLD_FRAME_GROUPED = 0x20
private const val FRAME_GROUPED = 0x40
private const val FRAME_PACKED = 0x0C
private const val FRAME_UNSYNCHRONISED = 0x02
private const val FRAME_HAS_LENGTH = 0x01

/** The lyrics in an ID3 2.3 or 2.4 tag, whose [flags] come from the tag's header. */
internal fun lyricsFromId3(bytes: ByteArray, version: Int, flags: Int): String? {
    // 2.3 marks the whole tag at once, 2.4 each frame.
    val tag = if (version == 3 && flags and UNSYNCHRONISED != 0) bytes.synchronised() else bytes
    var offset = 0
    if (flags and EXTENDED_HEADER != 0 && tag.size >= 4) {
        offset = if (version == 4) synchSafeInt(tag, 0) else bigEndianInt(tag, 0) + 4
        if (offset < 0) return null
    }
    while (offset + 10 <= tag.size) {
        val id = tag.copyOfRange(offset, offset + 4).decodeToString()
        if (id.all { it == '\u0000' }) return null
        val size = if (version == 4) synchSafeInt(tag, offset + 4) else bigEndianInt(tag, offset + 4)
        val payloadStart = offset + 10
        val payloadEnd = payloadStart + size
        if (size < 0 || payloadEnd > tag.size) return null
        if (id == "USLT") {
            val payload = tag.copyOfRange(payloadStart, payloadEnd)
            val frameFlags = tag[offset + 9].toInt()
            if (frameFlags and (if (version == 3) OLD_FRAME_PACKED else FRAME_PACKED) != 0) return null
            val grouped = frameFlags and (if (version == 3) OLD_FRAME_GROUPED else FRAME_GROUPED) != 0
            val lyrics = if (grouped) payload.drop(1).toByteArray() else payload
            if (version == 3) return parseUsltFrame(lyrics)
            val text = if (frameFlags and FRAME_HAS_LENGTH != 0) lyrics.drop(4).toByteArray() else lyrics
            return parseUsltFrame(if (frameFlags and FRAME_UNSYNCHRONISED != 0) text.synchronised() else text)
        }
        offset = payloadEnd
    }
    return null
}

// Takes out the zero written after every 0xFF so that players don't mistake it for the start of the music.
private fun ByteArray.synchronised(): ByteArray =
    filterIndexed { i, byte -> !(byte == 0.toByte() && i > 0 && this[i - 1] == 0xFF.toByte()) }.toByteArray()

private fun synchSafeInt(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0x7F) shl 21) or
        ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
        ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
        (bytes[offset + 3].toInt() and 0x7F)

private fun bigEndianInt(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)

// readNBytes requires API 33; minSdk is 26.
internal fun InputStream.readNBytesCompat(n: Int): ByteArray {
    val buffer = ByteArray(n)
    var totalRead = 0
    while (totalRead < n) {
        val read = read(buffer, totalRead, n - totalRead)
        if (read == -1) break
        totalRead += read
    }
    return if (totalRead == n) buffer else buffer.copyOf(totalRead)
}

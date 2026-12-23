package `in`.caffeinelabs.cassettecat.data.library

import android.net.Uri

sealed interface MusicSource {
    data object Local : MusicSource
    data object Subsonic : MusicSource
    data object Jellyfin : MusicSource
    data object ListeningRoomHost : MusicSource
    data object Radio : MusicSource
    // Playing on the paired computer: shown and controlled from the phone, never played on it.
    data object Desktop : MusicSource
    // A song from the paired computer's library, streamed to and played on this phone.
    data object Computer : MusicSource
}

val Song.isFromAnotherDevice: Boolean
    get() = source == MusicSource.ListeningRoomHost || source == MusicSource.Desktop || source == MusicSource.Computer

data class Song(
    // Source-prefixed, so ids are unique across libraries.
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val durationMs: Long,
    val contentUri: Uri,
    val source: MusicSource,
    val artUri: Uri? = null,
    val isFavorite: Boolean = false,
    val genres: List<String> = emptyList(),
    val releaseYear: Int? = null,
    val dateAddedMs: Long = 0L,
    val filePath: String? = null,
    val bitrateKbps: Int = 0,
    val country: String = "",
    val trackNumber: Int? = null,
    val discNumber: Int? = null
)

/** MediaStore can pack the disc into the thousands, so 1003 is disc 1, track 3. */
fun trackAndDisc(track: Int?, disc: Int? = null): Pair<Int?, Int?> {
    val packed = track ?: 0
    return (packed % 1000).takeIf { it > 0 } to (disc?.takeIf { it > 0 } ?: (packed / 1000).takeIf { it > 0 })
}

/** Tags like "2/3" give the disc or track before the total. */
fun leadingNumber(text: String?): Int? = text?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it > 0 }

/** Disc 1 when a numbered song doesn't say; null without a track number. */
val Song.albumDisc: Int? get() = if (trackNumber == null) null else discNumber ?: 1

/** By disc then track, with songs that have no track number last by title. */
val albumOrder: Comparator<Song> = compareBy<Song> { it.trackNumber == null }
    .thenBy { it.albumDisc }
    .thenBy { it.trackNumber ?: 0 }
    .thenBy { it.title.lowercase() }

fun List<Song>.inAlbumOrder(): List<Song> = sortedWith(albumOrder)

/** Each album's songs together and in track order, albums as they first appear. */
fun List<Song>.byAlbumInOrder(): List<Song> = groupBy { it.albumId }.values.flatMap { it.inAlbumOrder() }

fun songMatchKey(title: String, artist: String): String = title.trim().lowercase() + "\u001f" + artist.trim().lowercase()

package `in`.caffeinelabs.cassettecat.data.streaming.subsonic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SubsonicEnvelope(@SerialName("subsonic-response") val response: SubsonicResponse)

@Serializable
data class SubsonicResponse(
    val status: String,
    val type: String? = null,
    val error: SubsonicError? = null,
    val albumList2: SubsonicAlbumList2? = null,
    val album: SubsonicAlbum? = null,
    val searchResult3: SubsonicSearchResult3? = null,
    val lyricsList: SubsonicLyricsList? = null,
    val playQueue: SubsonicPlayQueue? = null,
    val sonicMatch: List<SubsonicSonicMatch> = emptyList(),
    val openSubsonicExtensions: List<SubsonicExtension> = emptyList(),
    val tokenInfo: SubsonicTokenInfo? = null
)

// Scored from 0 (unlike) to 1 (the same song).
@Serializable
data class SubsonicSonicMatch(val entry: SubsonicSong, val similarity: Double = 0.0)

@Serializable
data class SubsonicExtension(val name: String)

@Serializable
data class SubsonicTokenInfo(val username: String)

@Serializable
data class SubsonicPlayQueue(
    val entry: List<SubsonicPlayQueueEntry> = emptyList(),
    val current: String? = null,
    val position: Long = 0L,
    val changedBy: String? = null
)

@Serializable
data class SubsonicPlayQueueEntry(val id: String)

@Serializable
data class SubsonicLyricsList(val structuredLyrics: List<SubsonicStructuredLyrics> = emptyList())

@Serializable
data class SubsonicStructuredLyrics(
    val synced: Boolean = false,
    val offset: Long = 0L,
    val line: List<SubsonicLyricLine> = emptyList()
)

@Serializable
data class SubsonicLyricLine(val start: Long? = null, val value: String = "")

@Serializable
data class SubsonicError(val code: Int, val message: String)

@Serializable
data class SubsonicAlbumList2(val album: List<SubsonicAlbum> = emptyList())

@Serializable
data class SubsonicSearchResult3(val song: List<SubsonicSong> = emptyList())

@Serializable
data class SubsonicAlbum(
    val id: String,
    val name: String = "",
    val coverArt: String? = null,
    val year: Int? = null,
    val songCount: Int = 0,
    val song: List<SubsonicSong> = emptyList()
)

@Serializable
data class SubsonicSong(
    val id: String,
    val title: String,
    val albumId: String? = null,
    val artist: String? = null,
    val duration: Long = 0,
    val coverArt: String? = null,
    val starred: String? = null,
    val genre: String? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    val created: String? = null
)

package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.streaming.SavedSong
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig

/** What a library loaded, and how many of its albums it couldn't. */
class LibraryLoad(val songs: List<Song>, val missingAlbums: Int = 0)

interface LibraryRepository {
    suspend fun getSongs(): List<Song>
    suspend fun load(): LibraryLoad = LibraryLoad(getSongs())
    /** False when nothing was sent, as there's no usable sign-in or it isn't [account]'s any more. */
    suspend fun setFavorite(songId: String, favorite: Boolean, account: StreamingServerConfig? = null): Boolean

    suspend fun lyrics(songId: String): String? = null

    /** Signed in with the current account. */
    suspend fun streamUrl(songId: String): String? = null

    /** Songs saved at the last load, with links signed in with the account as it is now. */
    suspend fun fromSaved(saved: List<SavedSong>): List<Song> = emptyList()
}

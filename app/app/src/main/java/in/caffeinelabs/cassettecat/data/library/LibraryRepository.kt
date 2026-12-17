package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.streaming.SavedSong

/** What a library loaded, and how many of its albums it couldn't. */
class LibraryLoad(val songs: List<Song>, val missingAlbums: Int = 0)

interface LibraryRepository {
    suspend fun getSongs(): List<Song>
    suspend fun load(): LibraryLoad = LibraryLoad(getSongs())
    suspend fun setFavorite(songId: String, favorite: Boolean)

    suspend fun lyrics(songId: String): String? = null

    /** The song's address signed in with the account as it is now, for a server song. */
    suspend fun streamUrl(songId: String): String? = null

    /** Songs saved at the last load, with links signed in with the account as it is now. */
    internal suspend fun fromSaved(saved: List<SavedSong>): List<Song> = emptyList()
}

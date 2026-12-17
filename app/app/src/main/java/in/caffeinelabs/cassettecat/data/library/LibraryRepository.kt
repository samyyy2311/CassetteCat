package `in`.caffeinelabs.cassettecat.data.library

class LibraryLoad(val songs: List<Song>, val missingAlbums: Int = 0)

interface LibraryRepository {
    suspend fun getSongs(): List<Song>
    suspend fun load(): LibraryLoad = LibraryLoad(getSongs())
    suspend fun setFavorite(songId: String, favorite: Boolean)

    suspend fun lyrics(songId: String): String? = null

    /** Signed in with the current account. */
    suspend fun streamUrl(songId: String): String? = null
}

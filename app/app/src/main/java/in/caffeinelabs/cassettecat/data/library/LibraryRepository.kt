package `in`.caffeinelabs.cassettecat.data.library

interface LibraryRepository {
    suspend fun getSongs(): List<Song>
    suspend fun setFavorite(songId: String, favorite: Boolean)

    suspend fun lyrics(songId: String): String? = null

    /** The song's address signed in with the account as it is now, for a server song. */
    suspend fun streamUrl(songId: String): String? = null
}

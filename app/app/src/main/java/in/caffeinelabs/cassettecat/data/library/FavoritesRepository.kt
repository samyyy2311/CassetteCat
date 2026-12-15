package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.favoritesDataStore by preferencesDataStore(name = "favorites", corruptionHandler = resetWhenDamaged)
private val FAVORITE_IDS = stringSetPreferencesKey("favorite_song_ids")
private val LIKED_ARTISTS = stringSetPreferencesKey("liked_artists")

// The liked set for every library source; a streaming server's likes are mirrored in on each library load.
class FavoritesRepository(private val context: Context) {
    val favoriteIds: Flow<Set<String>> = context.favoritesDataStore.data.map { it[FAVORITE_IDS] ?: emptySet() }

    // Artists are liked by name, apart from their songs, and stay on the phone: they aren't sent as loves.
    val likedArtists: Flow<Set<String>> = context.favoritesDataStore.data.map { it[LIKED_ARTISTS] ?: emptySet() }

    suspend fun setArtistLiked(artist: String, liked: Boolean) {
        context.favoritesDataStore.edit { prefs ->
            val current = prefs[LIKED_ARTISTS] ?: emptySet()
            prefs[LIKED_ARTISTS] = if (liked) current + artist else current - artist
        }
    }

    suspend fun replaceLikedArtists(artists: Set<String>) {
        context.favoritesDataStore.edit { prefs -> prefs[LIKED_ARTISTS] = artists }
    }

    suspend fun setFavorite(songId: String, favorite: Boolean) {
        context.favoritesDataStore.edit { prefs ->
            val current = prefs[FAVORITE_IDS] ?: emptySet()
            prefs[FAVORITE_IDS] = if (favorite) current + songId else current - songId
        }
    }

    suspend fun mirror(sourceSongIds: Set<String>, likedIds: Set<String>) {
        context.favoritesDataStore.edit { prefs ->
            prefs[FAVORITE_IDS] = (prefs[FAVORITE_IDS] ?: emptySet()) - sourceSongIds + likedIds
        }
    }

    suspend fun replaceAll(songIds: Set<String>) {
        context.favoritesDataStore.edit { prefs -> prefs[FAVORITE_IDS] = songIds }
    }
}

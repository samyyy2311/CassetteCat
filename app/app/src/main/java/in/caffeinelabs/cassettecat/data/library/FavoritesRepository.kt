package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.ResetSettings
import `in`.caffeinelabs.cassettecat.data.resetWhenDamagedTo
import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val LIKES_LOST = booleanPreferencesKey("likes_lost")
private val LIKES_LOST_FOR_DESKTOP = booleanPreferencesKey("likes_lost_for_desktop")
internal val LIKES_STARTED_OVER = arrayOf(LIKES_LOST to true, LIKES_LOST_FOR_DESKTOP to true)
private val Context.favoritesDataStore by preferencesDataStore(
    name = ResetSettings.LIKES, corruptionHandler = resetWhenDamagedTo(ResetSettings.LIKES, *LIKES_STARTED_OVER)
)
private val FAVORITE_IDS = stringSetPreferencesKey("favorite_song_ids")
private val LIKED_ARTISTS = stringSetPreferencesKey("liked_artists")
private val LIKES_TO_ADD_ON_SERVER = stringSetPreferencesKey("likes_to_add_on_server")

/**
 * The saved likes. [lost] after they were damaged and started over, when a missing like doesn't mean it was taken back.
 * The computer brings back only the likes it knows, so the rest stay lost for the accounts after [lostForDesktop] is over.
 */
internal class SavedLikes(val ids: Set<String>, val lost: Boolean, val lostForDesktop: Boolean)

internal fun Preferences.savedLikes() =
    SavedLikes(this[FAVORITE_IDS].orEmpty(), this[LIKES_LOST] == true, this[LIKES_LOST_FOR_DESKTOP] == true)

internal fun MutablePreferences.recoverLikesFromDesktop() {
    remove(LIKES_LOST_FOR_DESKTOP)
}

// The liked set for every library source; a streaming server's likes are mirrored in on each library load.
class FavoritesRepository(private val context: Context) {
    val favoriteIds: Flow<Set<String>> = context.favoritesDataStore.data.map { it[FAVORITE_IDS] ?: emptySet() }

    internal suspend fun savedLikes(): SavedLikes = context.favoritesDataStore.data.first().savedLikes()

    suspend fun likesRecoveredFromDesktop() {
        context.favoritesDataStore.edit { it.recoverLikesFromDesktop() }
    }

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
            if (!favorite) prefs[LIKES_TO_ADD_ON_SERVER]?.let { prefs[LIKES_TO_ADD_ON_SERVER] = it - songId }
        }
    }

    /** Likes brought from another server that this one doesn't have yet, and would otherwise take back on a load. */
    suspend fun likesToAddOnServer(): Set<String> = context.favoritesDataStore.data.first()[LIKES_TO_ADD_ON_SERVER].orEmpty()

    suspend fun likeAddedOnServer(songId: String) {
        context.favoritesDataStore.edit { prefs -> prefs[LIKES_TO_ADD_ON_SERVER] = prefs[LIKES_TO_ADD_ON_SERVER].orEmpty() - songId }
    }

    internal suspend fun moveToServer(isFromServer: (String) -> Boolean, newId: (String) -> String, isOnServer: (String) -> Boolean) {
        context.favoritesDataStore.edit { prefs ->
            val moved = prefs[FAVORITE_IDS].orEmpty().filter(isFromServer).mapTo(HashSet(), newId)
            prefs[FAVORITE_IDS] = prefs[FAVORITE_IDS].orEmpty().filterNotTo(HashSet(), isFromServer) + moved
            prefs[LIKES_TO_ADD_ON_SERVER] =
                prefs[LIKES_TO_ADD_ON_SERVER].orEmpty().filterNotTo(HashSet(), isFromServer) + moved.filter(isOnServer)
        }
    }

    /** Likes set aside after a change of server whose songs are back: moved to them, queued for the server, and returned. */
    internal suspend fun findAgain(isSetAside: (String) -> Boolean, foundAgain: (String) -> String): Set<String> {
        var back = emptyMap<String, String>()
        context.favoritesDataStore.edit { prefs ->
            val liked = prefs[FAVORITE_IDS].orEmpty()
            back = liked.filter(isSetAside).associateWith(foundAgain).filter { (old, new) -> old != new }
            if (back.isEmpty()) return@edit
            prefs[FAVORITE_IDS] = liked - back.keys + back.values
            prefs[LIKES_TO_ADD_ON_SERVER] = prefs[LIKES_TO_ADD_ON_SERVER].orEmpty() + back.values
        }
        return back.values.toSet()
    }

    suspend fun mirror(sourceSongIds: Set<String>, likedIds: Set<String>) {
        context.favoritesDataStore.edit { prefs ->
            prefs[FAVORITE_IDS] = (prefs[FAVORITE_IDS] ?: emptySet()) - sourceSongIds + likedIds
        }
    }

    suspend fun replaceAll(songIds: Set<String>) {
        context.favoritesDataStore.edit { prefs ->
            prefs[FAVORITE_IDS] = songIds
            prefs.remove(LIKES_TO_ADD_ON_SERVER)
            prefs.remove(LIKES_LOST)
            prefs.remove(LIKES_LOST_FOR_DESKTOP)
        }
    }
}

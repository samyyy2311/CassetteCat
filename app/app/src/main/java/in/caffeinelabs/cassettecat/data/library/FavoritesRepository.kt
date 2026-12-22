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
private val EDITED_SINCE_SYNC = stringSetPreferencesKey("likes_edited_since_desktop_sync")

/**
 * [lost]: likes were damaged and reset, so a missing like doesn't mean it was removed.
 * [edited]: liked or unliked by hand since the computer last agreed on the song.
 */
internal class SavedLikes(val ids: Set<String>, val lost: Boolean, val lostForDesktop: Boolean, val edited: Set<String>)

internal fun Preferences.savedLikes() =
    SavedLikes(this[FAVORITE_IDS].orEmpty(), this[LIKES_LOST] == true, this[LIKES_LOST_FOR_DESKTOP] == true, this[EDITED_SINCE_SYNC].orEmpty())

internal fun MutablePreferences.setLike(songId: String, liked: Boolean) {
    val current = this[FAVORITE_IDS].orEmpty()
    this[FAVORITE_IDS] = if (liked) current + songId else current - songId
    this[EDITED_SINCE_SYNC] = this[EDITED_SINCE_SYNC].orEmpty() + songId
    if (!liked) this[LIKES_TO_ADD_ON_SERVER]?.let { this[LIKES_TO_ADD_ON_SERVER] = it - songId }
}

internal fun MutablePreferences.recoverLikesFromDesktop() {
    remove(LIKES_LOST_FOR_DESKTOP)
}

class FavoritesRepository(private val context: Context) {
    val favoriteIds: Flow<Set<String>> = context.favoritesDataStore.data.map { it[FAVORITE_IDS] ?: emptySet() }

    internal suspend fun savedLikes(): SavedLikes = context.favoritesDataStore.data.first().savedLikes()

    suspend fun likesRecoveredFromDesktop() {
        context.favoritesDataStore.edit { it.recoverLikesFromDesktop() }
    }

    // Liked artists stay on the phone and aren't sent as loves.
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
            prefs.setLike(songId, favorite)
        }
    }

    internal suspend fun agreedWithDesktop(songIds: Set<String>) {
        context.favoritesDataStore.edit { prefs -> prefs[EDITED_SINCE_SYNC]?.let { prefs[EDITED_SINCE_SYNC] = it - songIds } }
    }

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
            prefs[EDITED_SINCE_SYNC]?.let { prefs[EDITED_SINCE_SYNC] = it.filterNotTo(HashSet(), isFromServer) }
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
            prefs.remove(EDITED_SINCE_SYNC)
            prefs.remove(LIKES_LOST)
            prefs.remove(LIKES_LOST_FOR_DESKTOP)
        }
    }
}

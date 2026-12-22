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
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex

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
private val EDITED_BEFORE_SYNC = stringSetPreferencesKey("likes_edited_before_desktop_sync")

/** Held while a server takes a like and the phone saves it, so a sync's older like can't land in between. */
internal val serverLikes = Mutex()

// How often each like changed on this phone since the app started.
private val likeChanges = ConcurrentHashMap<String, Int>()

internal fun likeChangesSoFar(): Map<String, Int> = HashMap(likeChanges)

/**
 * [lost]: likes were damaged and reset, so a missing like doesn't mean it was removed.
 * [edited]: liked or unliked by hand since the computer last agreed on the song.
 */
internal class SavedLikes(val ids: Set<String>, val lost: Boolean, val lostForDesktop: Boolean, val edited: Set<String>)

internal fun Preferences.savedLikes() =
    SavedLikes(this[FAVORITE_IDS].orEmpty(), this[LIKES_LOST] == true, this[LIKES_LOST_FOR_DESKTOP] == true, this[EDITED_BEFORE_SYNC].orEmpty() + this[EDITED_SINCE_SYNC].orEmpty())

internal fun MutablePreferences.setLike(songId: String, liked: Boolean) {
    likeChanges.merge(songId, 1, Int::plus)
    val current = this[FAVORITE_IDS].orEmpty()
    this[FAVORITE_IDS] = if (liked) current + songId else current - songId
    this[EDITED_SINCE_SYNC] = this[EDITED_SINCE_SYNC].orEmpty() + songId
    if (!liked) this[LIKES_TO_ADD_ON_SERVER]?.let { this[LIKES_TO_ADD_ON_SERVER] = it - songId }
}

/** Sets the edits so far apart, so one made while the sync waits is told from those it has read. */
internal fun MutablePreferences.startDesktopSync() {
    val edited = this[EDITED_SINCE_SYNC].orEmpty()
    if (edited.isEmpty()) return
    this[EDITED_BEFORE_SYNC] = this[EDITED_BEFORE_SYNC].orEmpty() + edited
    remove(EDITED_SINCE_SYNC)
}

/** Leaves songs edited since the sync started as they are, and returns them. */
internal fun MutablePreferences.mirrorDesktop(like: Set<String>, unlike: Set<String>): Set<String> {
    val editedSince = this[EDITED_SINCE_SYNC].orEmpty()
    this[FAVORITE_IDS] = this[FAVORITE_IDS].orEmpty() - (unlike - editedSince) + (like - editedSince)
    (like + unlike - editedSince).forEach { likeChanges.merge(it, 1, Int::plus) }
    return editedSince
}

/** Leaves likes changed since [changesBefore] as they are, as the server's list can be older, and returns their songs. */
internal fun MutablePreferences.mirrorServer(songIds: Set<String>, likedIds: Set<String>, changesBefore: Map<String, Int>): Set<String> {
    val changed = songIds.filterTo(HashSet()) { likeChanges[it] != changesBefore[it] }
    this[FAVORITE_IDS] = this[FAVORITE_IDS].orEmpty() - (songIds - changed) + (likedIds - changed)
    return changed
}

internal fun MutablePreferences.agreeWithDesktop(songIds: Set<String>) {
    this[EDITED_BEFORE_SYNC]?.let { this[EDITED_BEFORE_SYNC] = it - songIds }
}

private fun MutablePreferences.moveEdits(newId: (String) -> String) {
    for (key in listOf(EDITED_BEFORE_SYNC, EDITED_SINCE_SYNC)) this[key]?.let { this[key] = it.mapTo(HashSet(), newId) }
}

internal fun MutablePreferences.moveLikesToServer(isFromServer: (String) -> Boolean, newId: (String) -> String, isOnServer: (String) -> Boolean) {
    val moved = this[FAVORITE_IDS].orEmpty().filter(isFromServer).mapTo(HashSet(), newId)
    this[FAVORITE_IDS] = this[FAVORITE_IDS].orEmpty().filterNotTo(HashSet(), isFromServer) + moved
    this[LIKES_TO_ADD_ON_SERVER] =
        this[LIKES_TO_ADD_ON_SERVER].orEmpty().filterNotTo(HashSet(), isFromServer) + moved.filter(isOnServer)
    moveEdits { if (isFromServer(it)) newId(it) else it }
}

internal fun MutablePreferences.findLikesAgain(isSetAside: (String) -> Boolean, foundAgain: (String) -> String): Set<String> {
    moveEdits { if (isSetAside(it)) foundAgain(it) else it }
    val liked = this[FAVORITE_IDS].orEmpty()
    val back = liked.filter(isSetAside).associateWith(foundAgain).filter { (old, new) -> old != new }
    if (back.isEmpty()) return emptySet()
    this[FAVORITE_IDS] = liked - back.keys + back.values
    this[LIKES_TO_ADD_ON_SERVER] = this[LIKES_TO_ADD_ON_SERVER].orEmpty() + back.values
    return back.values.toSet()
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

    internal suspend fun likesForDesktopSync(): SavedLikes = context.favoritesDataStore.edit { it.startDesktopSync() }.savedLikes()

    internal suspend fun editedSinceSyncStarted(songId: String): Boolean =
        songId in context.favoritesDataStore.data.first()[EDITED_SINCE_SYNC].orEmpty()

    internal suspend fun mirrorDesktop(like: Set<String>, unlike: Set<String>): Set<String> {
        var editedSince = emptySet<String>()
        context.favoritesDataStore.edit { editedSince = it.mirrorDesktop(like, unlike) }
        return editedSince
    }

    internal suspend fun agreedWithDesktop(songIds: Set<String>) {
        context.favoritesDataStore.edit { it.agreeWithDesktop(songIds) }
    }

    suspend fun likesToAddOnServer(): Set<String> = context.favoritesDataStore.data.first()[LIKES_TO_ADD_ON_SERVER].orEmpty()

    suspend fun likeAddedOnServer(songId: String) {
        context.favoritesDataStore.edit { prefs -> prefs[LIKES_TO_ADD_ON_SERVER] = prefs[LIKES_TO_ADD_ON_SERVER].orEmpty() - songId }
    }

    internal suspend fun moveToServer(isFromServer: (String) -> Boolean, newId: (String) -> String, isOnServer: (String) -> Boolean) {
        context.favoritesDataStore.edit { it.moveLikesToServer(isFromServer, newId, isOnServer) }
    }

    /** Likes set aside after a change of server whose songs are back: moved to them, queued for the server, and returned. */
    internal suspend fun findAgain(isSetAside: (String) -> Boolean, foundAgain: (String) -> String): Set<String> {
        var back = emptySet<String>()
        context.favoritesDataStore.edit { back = it.findLikesAgain(isSetAside, foundAgain) }
        return back
    }

    internal suspend fun mirrorServer(songIds: Set<String>, likedIds: Set<String>, changesBefore: Map<String, Int>): Set<String> {
        var changed = emptySet<String>()
        context.favoritesDataStore.edit { changed = it.mirrorServer(songIds, likedIds, changesBefore) }
        return changed
    }

    suspend fun replaceAll(songIds: Set<String>) {
        context.favoritesDataStore.edit { prefs ->
            prefs[FAVORITE_IDS] = songIds
            prefs.remove(LIKES_TO_ADD_ON_SERVER)
            prefs.remove(EDITED_SINCE_SYNC)
            prefs.remove(EDITED_BEFORE_SYNC)
            prefs.remove(LIKES_LOST)
            prefs.remove(LIKES_LOST_FOR_DESKTOP)
        }
    }
}

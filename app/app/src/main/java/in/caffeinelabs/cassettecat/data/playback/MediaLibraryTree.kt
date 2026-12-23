package `in`.caffeinelabs.cassettecat.data.playback

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import `in`.caffeinelabs.cassettecat.R
import `in`.caffeinelabs.cassettecat.data.library.inAlbumOrder
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.PlaylistRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songsIn
import `in`.caffeinelabs.cassettecat.data.library.local.LocalLibraryRepository
import `in`.caffeinelabs.cassettecat.data.radio.RadioBrowserApiClient
import `in`.caffeinelabs.cassettecat.data.radio.RadioFavoritesRepository
import `in`.caffeinelabs.cassettecat.data.radio.toSong
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSongs
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.libraryOf
import `in`.caffeinelabs.cassettecat.data.streaming.savedServerSongs
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val ROOT_ID = "root"
private const val LIKED_SONGS_ID = "liked_songs"
private const val PLAYLISTS_ID = "playlists"
private const val ALBUMS_ID = "albums"
private const val ARTISTS_ID = "artists"
private const val ALL_SONGS_ID = "all_songs"
private const val RADIO_ID = "radio"
private const val RADIO_FAVORITES_ID = "radio_favorites"
private const val RADIO_TOP_ID = "radio_top"
private const val PLAYLIST_PREFIX = "playlist:"
private const val ALBUM_PREFIX = "album:"
private const val ARTIST_PREFIX = "artist:"
private const val RADIO_STATION_PREFIX = "radio:"
private const val EMPTY_LIBRARY_MESSAGE_ID = "empty_library_message"
private const val EMPTY_RADIO_MESSAGE_ID = "empty_radio_message"
private const val SEARCH_LIBRARY_LIMIT = 25
private const val SEARCH_RADIO_LIMIT = 15

class MediaLibraryTree(private val context: Context) {
    private val localLibrary = LocalLibraryRepository(context)
    private val playlistRepository = PlaylistRepository(context)
    private val favoritesRepository = FavoritesRepository(context)
    private val radioFavoritesRepository = RadioFavoritesRepository(context)
    private val radioBrowserApiClient = RadioBrowserApiClient()
    private val autoplayPicker = AutoplayPicker(ListeningStatsRepository(context))
    private val servers = StreamingServerRepository(context)
    private val serverLibraries = CredentialStore(context).let { credentials ->
        mapOf(
            StreamingProtocol.SUBSONIC to SubsonicLibraryRepository(servers, credentials),
            StreamingProtocol.JELLYFIN to JellyfinLibraryRepository(servers, credentials)
        )
    }

    // Resolves stations from recent browsing that aren't favorites.
    @Volatile private var cachedRadioResults: Map<String, Song> = emptyMap()

    val rootItem: MediaItem = folderItem(ROOT_ID, "CassetteCat")

    suspend fun item(mediaId: String): MediaItem? = when {
        mediaId == ROOT_ID -> rootItem
        mediaId == LIKED_SONGS_ID -> folderItem(LIKED_SONGS_ID, context.getString(R.string.auto_liked_songs))
        mediaId == PLAYLISTS_ID -> folderItem(PLAYLISTS_ID, context.getString(R.string.auto_playlists))
        mediaId == ALBUMS_ID -> folderItem(ALBUMS_ID, context.getString(R.string.auto_albums))
        mediaId == ARTISTS_ID -> folderItem(ARTISTS_ID, context.getString(R.string.auto_artists))
        mediaId == ALL_SONGS_ID -> folderItem(ALL_SONGS_ID, context.getString(R.string.auto_all_songs))
        mediaId == RADIO_ID -> folderItem(RADIO_ID, context.getString(R.string.auto_radio))
        mediaId == RADIO_FAVORITES_ID -> folderItem(RADIO_FAVORITES_ID, context.getString(R.string.auto_radio_favorites))
        mediaId == RADIO_TOP_ID -> folderItem(RADIO_TOP_ID, context.getString(R.string.auto_top_stations))
        mediaId == EMPTY_LIBRARY_MESSAGE_ID -> messageItem()
        mediaId == EMPTY_RADIO_MESSAGE_ID -> messageItem(EMPTY_RADIO_MESSAGE_ID, context.getString(R.string.auto_no_radio_favorites))

        mediaId.startsWith(RADIO_STATION_PREFIX) -> {
            val favoriteSong = radioFavoritesRepository.favoriteStations.first().map { it.toSong(context.getString(R.string.source_radio)) }.firstOrNull { it.id == mediaId }
            (favoriteSong ?: cachedRadioResults[mediaId])?.toMediaItem(context)
        }

        mediaId.startsWith(PLAYLIST_PREFIX) -> playlistRepository.playlists.first()
            .firstOrNull { it.id == mediaId.removePrefix(PLAYLIST_PREFIX) }
            ?.let { folderItem(mediaId, it.name) }

        mediaId.startsWith(ALBUM_PREFIX) -> localLibrary.getSongs()
            .firstOrNull { it.albumId == mediaId.removePrefix(ALBUM_PREFIX) }
            ?.let { folderItem(mediaId, it.album) }

        mediaId.startsWith(ARTIST_PREFIX) -> folderItem(mediaId, mediaId.removePrefix(ARTIST_PREFIX))

        else -> localLibrary.getSongs().firstOrNull { it.id == mediaId }?.toMediaItem(context) ?: serverSongItem(mediaId)
    }

    // From the list saved at the last library load, so the car doesn't wait for the server.
    private suspend fun serverSongs(): List<Song> = savedServerSongs(context, servers)

    // With the covers, genres and years that autoplay picks by and shows. Likes may have changed since the list was saved.
    private suspend fun serverLibrarySongs(): List<Song> = withContext(Dispatchers.Default) {
        val liked = favoritesRepository.favoriteIds.first()
        serverLibraries.flatMap { (protocol, library) ->
            val saved = ServerSongs.load(context, protocol).libraryOf(servers.config(protocol).first())
            runCatching { library.fromSaved(saved) }.getOrDefault(emptyList())
        }.map { it.copy(isFavorite = it.id in liked) }
    }

    suspend fun song(id: String): Song? =
        localLibrary.getSongs().firstOrNull { it.id == id } ?: serverLibrarySongs().firstOrNull { it.id == id }

    private suspend fun serverSongItem(mediaId: String): MediaItem? {
        val song = serverSongs().firstOrNull { it.id == mediaId } ?: return null
        val protocol = if (song.source == MusicSource.Subsonic) StreamingProtocol.SUBSONIC else StreamingProtocol.JELLYFIN
        val address = runCatching { serverLibraries.getValue(protocol).streamUrl(mediaId) }.getOrNull() ?: return null
        return song.copy(contentUri = address.toUri()).toMediaItem(context)
    }

    suspend fun localSongItems(ids: Collection<String>): Map<String, MediaItem> {
        val wanted = ids.toSet()
        return localLibrary.getSongs().filter { it.id in wanted }.associate { it.id to it.toMediaItem(context) }
    }

    suspend fun autoplayItems(seed: Song, exclude: Set<String>): List<MediaItem> {
        val blackout = ServiceSettingsRepository(context).settings.first().offlineBlackoutMode
        val songs = (localLibrary.getSongs() + if (blackout) emptyList() else serverLibrarySongs())
            .fromChosenSource(AppPreferencesRepository(context).preferences.first().librarySourceFilter, servers.signedIn())
        val known = songs.firstOrNull { it.id == seed.id } ?: seed
        return autoplayPicker.pick(songs, known, exclude + seed.id, previous = known).map { it.toMediaItem(context) }
    }

    suspend fun children(parentId: String): List<MediaItem>? {
        val songs = localLibrary.getSongs()
        return when {
            parentId == ROOT_ID -> if (songs.isEmpty()) {
                listOfNotNull(
                    messageItem(),
                    folderItem(LIKED_SONGS_ID, context.getString(R.string.auto_liked_songs)).takeIf { serverSongs().isNotEmpty() },
                    folderItem(PLAYLISTS_ID, context.getString(R.string.auto_playlists)),
                    folderItem(RADIO_ID, context.getString(R.string.auto_radio))
                )
            } else {
                listOf(
                    folderItem(LIKED_SONGS_ID, context.getString(R.string.auto_liked_songs)),
                    folderItem(PLAYLISTS_ID, context.getString(R.string.auto_playlists)),
                    folderItem(ALBUMS_ID, context.getString(R.string.auto_albums)),
                    folderItem(ARTISTS_ID, context.getString(R.string.auto_artists)),
                    folderItem(ALL_SONGS_ID, context.getString(R.string.auto_all_songs)),
                    folderItem(RADIO_ID, context.getString(R.string.auto_radio))
                )
            }

            parentId == RADIO_ID -> listOf(
                folderItem(RADIO_FAVORITES_ID, context.getString(R.string.auto_radio_favorites)),
                folderItem(RADIO_TOP_ID, context.getString(R.string.auto_top_stations))
            )

            parentId == RADIO_FAVORITES_ID -> {
                val favorites = radioFavoritesRepository.favoriteStations.first().map { it.toSong(context.getString(R.string.source_radio)) }
                if (favorites.isEmpty()) listOf(messageItem(EMPTY_RADIO_MESSAGE_ID, context.getString(R.string.auto_no_radio_favorites)))
                else favorites.map { it.toMediaItem(context) }
            }

            parentId == RADIO_TOP_ID -> {
                val top = (runCatching { radioBrowserApiClient.topStations() }.getOrNull() ?: emptyList()).map { it.toSong(context.getString(R.string.source_radio)) }
                cacheRadioResults(top)
                top.map { it.toMediaItem(context) }
            }

            parentId == LIKED_SONGS_ID -> {
                val liked = favoritesRepository.favoriteIds.first()
                (songs + serverSongs()).filter { it.id in liked }.map { it.toMediaItem(context) }
            }

            parentId == ALL_SONGS_ID -> songs.map { it.toMediaItem(context) }

            parentId == PLAYLISTS_ID -> playlistRepository.playlists.first()
                .map { folderItem(PLAYLIST_PREFIX + it.id, it.name) }

            parentId.startsWith(PLAYLIST_PREFIX) -> {
                val playlist = playlistRepository.playlists.first()
                .firstOrNull { it.id == parentId.removePrefix(PLAYLIST_PREFIX) } ?: return emptyList()
                playlist.songsIn(songs + serverSongs(), favoritesRepository.favoriteIds.first()).map { it.toMediaItem(context) }
            }

            parentId == ALBUMS_ID -> songs.groupBy { it.albumId }
                .map { (albumId, albumSongs) -> folderItem(ALBUM_PREFIX + albumId, albumSongs.first().album) }
                .sortedBy { it.mediaMetadata.title?.toString()?.lowercase() }

            parentId.startsWith(ALBUM_PREFIX) ->
                songs.filter { it.albumId == parentId.removePrefix(ALBUM_PREFIX) }.inAlbumOrder().map { it.toMediaItem(context) }

            parentId == ARTISTS_ID -> songs.map { it.artist }.distinct().sortedBy { it.lowercase() }
                .map { folderItem(ARTIST_PREFIX + it, it) }

            parentId.startsWith(ARTIST_PREFIX) ->
                songs.filter { it.artist == parentId.removePrefix(ARTIST_PREFIX) }.map { it.toMediaItem(context) }

            else -> null
        }
    }

    suspend fun search(query: String): List<MediaItem> {
        if (query.isBlank()) return emptyList()
        val librarySongs = localLibrary.getSongs()
            .filter { it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true) }
            .take(SEARCH_LIBRARY_LIMIT)
        val radioSongs = (runCatching { radioBrowserApiClient.search(query, limit = SEARCH_RADIO_LIMIT) }.getOrNull() ?: emptyList())
            .map { it.toSong(context.getString(R.string.source_radio)) }
        cacheRadioResults(radioSongs)
        return (librarySongs + radioSongs).map { it.toMediaItem(context) }
    }

    private fun cacheRadioResults(stations: List<Song>) {
        cachedRadioResults = cachedRadioResults + stations.associateBy { it.id }
    }

    private fun folderItem(id: String, title: String): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build()
        )
        .build()

    private fun messageItem(
        id: String = EMPTY_LIBRARY_MESSAGE_ID,
        text: String = context.getString(R.string.auto_finish_setup)
    ): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(text)
                .setIsBrowsable(false)
                .setIsPlayable(false)
                .build()
        )
        .build()
}

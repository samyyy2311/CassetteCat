package `in`.caffeinelabs.cassettecat.ui.screens.stats

import `in`.caffeinelabs.cassettecat.data.stats.HistoryTooLargeException
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.R as LucideR
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.data.library.PlaylistRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.HistoryImport
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareSheet
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import java.io.IOException
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The library song a play from elsewhere was of: the same title and artist, or the same title by the song's main
 * artist, as other services often credit only the first. With no artist, a title only one song has.
 */
internal fun librarySongFinder(songs: Collection<Song>): (String, String) -> Song? {
    val byKey = songs.associateBy { songMatchKey(it.title, it.artist) }
    val byMainArtist = songs.groupBy { songMatchKey(it.title, it.artist.splitArtists().firstOrNull().orEmpty()) }
    val byTitle = songs.groupBy { it.title.trim().lowercase() }
    return { title, artist ->
        if (artist.isBlank()) byTitle[title.trim().lowercase()]?.singleOrNull()
        else byKey[songMatchKey(title, artist)] ?: byMainArtist[songMatchKey(title, artist)]?.singleOrNull()
    }
}

/**
 * Reads the chosen files and adds what they hold to the record, outside the screen, so leaving it doesn't stop an
 * import halfway. A file that can't be read stops the import, so the record never takes part of one.
 */
class HistoryImportViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = ListeningStatsRepository(app)

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    /** What the last import came to, to tell the person once. */
    private val _outcome = MutableStateFlow<ImportOutcome?>(null)
    val outcome: StateFlow<ImportOutcome?> = _outcome.asStateFlow()

    /** Playlists the last import found, matched to the library, until the person takes them or not. */
    private val _playlistOffer = MutableStateFlow<PlaylistOffer?>(null)
    val playlistOffer: StateFlow<PlaylistOffer?> = _playlistOffer.asStateFlow()

    fun import(uris: List<Uri>, songs: Collection<Song>) {
        if (uris.isEmpty() || _importing.value) return
        _importing.value = true
        viewModelScope.launch {
            _outcome.value = try {
                val (listens, offer) = withContext(Dispatchers.IO) { read(uris, songs) }
                _playlistOffer.value = offer.takeIf { it.playlists.isNotEmpty() }
                if (listens.isEmpty()) {
                    if (_playlistOffer.value == null) ImportOutcome.NothingFound else null
                } else {
                    val added = repository.addImported(listens)
                    // The computer skips the listens it has, so it takes only the imported ones.
                    if (added > 0) DesktopRemoteRepository.getInstance(getApplication()).resendHistory()
                    ImportOutcome.Added(added)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HistoryTooLargeException) {
                ImportOutcome.TooLarge
            } catch (e: Exception) {
                // A file the app was refused, or one that ended halfway: nothing from this import is kept.
                ImportOutcome.Failed
            } catch (e: OutOfMemoryError) {
                ImportOutcome.TooLarge
            } finally {
                _importing.value = false
            }
        }
    }

    fun importPlaylists() {
        val offer = _playlistOffer.value ?: return
        _playlistOffer.value = null
        viewModelScope.launch {
            try {
                PlaylistRepository(getApplication()).import(offer.playlists)
                _outcome.value = ImportOutcome.PlaylistsAdded(offer.count)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Storage was full or couldn't be written: nothing was saved, so the same offer can be taken again.
                if (_playlistOffer.value == null) _playlistOffer.value = offer
            }
        }
    }

    fun declinePlaylists() {
        _playlistOffer.value = null
    }

    fun outcomeShown() {
        _outcome.value = null
    }

    private fun read(uris: List<Uri>, songs: Collection<Song>): Pair<List<Listen>, PlaylistOffer> {
        val resolver = getApplication<Application>().contentResolver
        val findSong = librarySongFinder(songs)
        val import = HistoryImport(findSong)
        uris.forEach { uri ->
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }.orEmpty()
            val input = resolver.openInputStream(uri) ?: throw IOException("Couldn't open $name")
            input.use { import.add(name, it) }
        }
        val playlists = import.playlists()
        val matched = playlists.map { playlist ->
            Playlist(name = playlist.name, songIds = playlist.songs.mapNotNull { (title, artist) -> findSong(title, artist)?.id })
        }
        return import.listens() to PlaylistOffer(matched, playlists.sumOf { it.listed })
    }
}

/** Playlists from an import, holding only the songs in the library, of [songsTotal] the service listed. */
class PlaylistOffer(val playlists: List<Playlist>, val songsTotal: Int) {
    val count = playlists.count { it.songIds.isNotEmpty() }
    val songsFound = playlists.sumOf { it.songIds.size }
}

sealed interface ImportOutcome {
    data class Added(val count: Int) : ImportOutcome
    data object NothingFound : ImportOutcome
    data object Failed : ImportOutcome
    data object TooLarge : ImportOutcome
    data class PlaylistsAdded(val count: Int) : ImportOutcome
}

/** Importing listening history: [start] explains what to choose, then opens the picker; [importing] while it reads. */
internal class HistoryImporter(val importing: Boolean, val start: () -> Unit)

@Composable
internal fun rememberHistoryImporter(songs: Collection<Song>, viewModel: HistoryImportViewModel = viewModel()): HistoryImporter {
    val context = LocalContext.current
    val resources = LocalResources.current
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val outcome by viewModel.outcome.collectAsStateWithLifecycle()
    val playlistOffer by viewModel.playlistOffer.collectAsStateWithLifecycle()
    var explaining by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        viewModel.import(uris, songs)
    }
    LaunchedEffect(outcome) {
        val message = when (val shown = outcome ?: return@LaunchedEffect) {
            is ImportOutcome.Added ->
                if (shown.count == 0) resources.getString(AppR.string.stats_import_nothing_new)
                else resources.getQuantityString(AppR.plurals.stats_import_added, shown.count, NumberFormat.getIntegerInstance().format(shown.count))
            ImportOutcome.NothingFound -> resources.getString(AppR.string.stats_import_unreadable)
            ImportOutcome.Failed -> resources.getString(AppR.string.stats_import_failed)
            ImportOutcome.TooLarge -> resources.getString(AppR.string.stats_import_too_large)
            is ImportOutcome.PlaylistsAdded -> resources.getQuantityString(AppR.plurals.stats_import_playlists_added, shown.count, shown.count)
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        viewModel.outcomeShown()
    }
    playlistOffer?.let { offer ->
        val format = NumberFormat.getIntegerInstance()
        AppDialog(
            title = pluralStringResource(AppR.plurals.stats_import_playlists_title, offer.count, offer.count),
            message = stringResource(AppR.string.stats_import_playlists_message, format.format(offer.songsFound), format.format(offer.songsTotal)),
            onDismiss = viewModel::declinePlaylists,
            dismissLabel = stringResource(AppR.string.action_skip),
            confirmLabel = stringResource(AppR.string.stats_import_playlists_confirm),
            // None of their songs are in the library, so there's nothing to add.
            confirmEnabled = offer.count > 0,
            onConfirm = viewModel::importPlaylists
        )
    }
    if (explaining) {
        ImportSheet(
            onChoose = {
                explaining = false
                launcher.launch(arrayOf("*/*"))
            },
            onDismiss = { explaining = false }
        )
    }
    return HistoryImporter(importing) { explaining = true }
}

private class ImportSource(val name: Int, val where: Int)

private val importSources = listOf(
    ImportSource(AppR.string.import_spotify, AppR.string.import_spotify_where),
    ImportSource(AppR.string.import_apple_music, AppR.string.import_apple_music_where),
    ImportSource(AppR.string.import_youtube_music, AppR.string.import_youtube_music_where),
    ImportSource(AppR.string.import_listenbrainz, AppR.string.import_listenbrainz_where)
)

@Composable
private fun ImportSheet(onChoose: () -> Unit, onDismiss: () -> Unit) {
    ShareSheet(title = stringResource(AppR.string.stats_import), onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(AppR.string.stats_import_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                importSources.forEachIndexed { index, source ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHighest)
                    Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFontFamily),
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.width(24.dp)
                        )
                        Column {
                            Text(stringResource(source.name), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(source.where),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(LucideR.drawable.lucide_ic_shield_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(AppR.string.stats_import_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = hapticClick(onChoose), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(AppR.string.stats_import_choose))
            }
        }
    }
}

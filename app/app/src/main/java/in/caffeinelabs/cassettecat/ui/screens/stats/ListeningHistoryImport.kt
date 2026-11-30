package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.HistoryImport
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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

/** Importing listening history: [start] explains what to choose, then opens the picker; [importing] while it reads. */
internal class HistoryImporter(val importing: Boolean, val start: () -> Unit)

@Composable
internal fun rememberHistoryImporter(songs: Collection<Song>, repository: ListeningStatsRepository): HistoryImporter {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var explaining by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val resolver = context.contentResolver
            val existing = repository.listens.first()
            val listens = withContext(Dispatchers.IO) {
                val import = HistoryImport(librarySongFinder(songs))
                uris.forEach { uri ->
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }.orEmpty()
                    // A file that can't be read adds nothing, and the message below says no history was found.
                    runCatching { resolver.openInputStream(uri)?.use { import.add(name, it) } }
                }
                import.listens()
            }
            val added = repository.addListens(withContext(Dispatchers.Default) { HistoryImport.withoutRepeats(listens, existing) })
            importing = false
            val message = when {
                listens.isEmpty() -> resources.getString(AppR.string.stats_import_unreadable)
                added == 0 -> resources.getString(AppR.string.stats_import_nothing_new)
                else -> resources.getQuantityString(AppR.plurals.stats_import_added, added, NumberFormat.getIntegerInstance().format(added))
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    if (explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(AppR.string.stats_import)) },
            text = { Text(stringResource(AppR.string.stats_import_message)) },
            confirmButton = {
                TextButton(onClick = hapticClick {
                    explaining = false
                    launcher.launch(arrayOf("*/*"))
                }) { Text(stringResource(AppR.string.stats_import_choose)) }
            },
            dismissButton = {
                TextButton(onClick = hapticClick { explaining = false }) { Text(stringResource(AppR.string.action_cancel)) }
            }
        )
    }
    return HistoryImporter(importing) { explaining = true }
}

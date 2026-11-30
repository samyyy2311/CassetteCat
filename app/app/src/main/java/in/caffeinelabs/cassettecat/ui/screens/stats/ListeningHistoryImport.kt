package `in`.caffeinelabs.cassettecat.ui.screens.stats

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R as LucideR
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.HistoryImport
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareSheet
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import java.text.NumberFormat
import java.io.IOException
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
            val added = try {
                repository.addListens(withContext(Dispatchers.Default) { HistoryImport.withoutRepeats(listens, existing) })
            } catch (e: IOException) {
                null
            } finally {
                importing = false
            }
            val message = when {
                added == null -> resources.getString(AppR.string.stats_import_failed)
                listens.isEmpty() -> resources.getString(AppR.string.stats_import_unreadable)
                added == 0 -> resources.getString(AppR.string.stats_import_nothing_new)
                else -> resources.getQuantityString(AppR.plurals.stats_import_added, added, NumberFormat.getIntegerInstance().format(added))
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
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
                    .clip(RoundedCornerShape(12.dp))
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

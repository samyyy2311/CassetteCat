package `in`.caffeinelabs.cassettecat.ui.screens.settings

import `in`.caffeinelabs.cassettecat.data.backup.RestorePutBackException
import androidx.compose.runtime.produceState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.backup.BackupRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.stats.writeListensCsv
import `in`.caffeinelabs.cassettecat.data.stats.writeListensJsonl
import `in`.caffeinelabs.cassettecat.ui.components.PageHeader
import android.net.Uri
import java.io.Writer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.AndroidViewModel
import android.app.Application

@Composable
fun BackupRestoreScreen(onBack: () -> Unit, modifier: Modifier = Modifier, listBottomPadding: Dp = 0.dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backupRepository = remember { BackupRepository(context) }
    val backupCreatedMessage = stringResource(AppR.string.backup_created)
    val backupFailedMessage = stringResource(AppR.string.backup_create_failed)
    val restoreSuccessMessage = stringResource(AppR.string.backup_restore_success)
    val blackoutKeptMessage = stringResource(AppR.string.backup_restore_blackout_kept)
    val restoreFailedMessage = stringResource(AppR.string.backup_restore_failed)
    val putBackMessage = stringResource(AppR.string.backup_restore_put_back)
    val notPutBackMessage = stringResource(AppR.string.backup_restore_not_put_back)
    val downloadsGoneMessage = stringResource(AppR.string.backup_restore_put_back_without_downloads)
    val musicAccessMessage = stringResource(AppR.string.backup_restore_needs_music)
    val computerBackupDoneMessage = stringResource(AppR.string.backup_computer_done)
    val computerBackupFailedMessage = stringResource(AppR.string.backup_computer_failed)
    val computerRestoreUnavailableMessage = stringResource(AppR.string.backup_computer_restore_unavailable)
    val desktopRemote = remember { DesktopRemoteRepository.getInstance(context) }
    val desktopState by desktopRemote.state.collectAsStateWithLifecycle()

    var backupToRestore by remember { mutableStateOf<String?>(null) }
    val changesServer by produceState(false, backupToRestore) { value = backupToRestore?.let { backupRepository.changesServer(it) } == true }
    var resultMessage by remember { mutableStateOf<String?>(null) }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                // Leaving the screen halfway would leave an empty or broken file.
                val wrote = withContext(NonCancellable) {
                    runCatching {
                        val json = backupRepository.createBackup()
                        withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } != null }
                    }.getOrDefault(false)
                }
                resultMessage = if (wrote) backupCreatedMessage else backupFailedMessage
            }
        }
    }

    val exportDoneMessage = stringResource(AppR.string.backup_export_done)
    val exportFailedMessage = stringResource(AppR.string.backup_export_failed)
    val exporter: ListeningExportViewModel = viewModel()
    val exported by exporter.exported.collectAsStateWithLifecycle()
    LaunchedEffect(exported) {
        val wrote = exported ?: return@LaunchedEffect
        resultMessage = if (wrote) exportDoneMessage else exportFailedMessage
        exporter.exportShown()
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let { exporter.export(it, ::writeListensCsv) }
    }
    // A type of its own would make some file pickers add their own extension to the name.
    val jsonlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let { exporter.export(it, ::writeListensJsonl) }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = backupRepository.readBackup(uri)
                if (text == null) resultMessage = restoreFailedMessage else backupToRestore = text
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(stringResource(AppR.string.backup_title), onBack)

        Text(
            stringResource(AppR.string.backup_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp)
        )

        Spacer(Modifier.height(24.dp))

        SettingsSection(title = stringResource(AppR.string.backup_section)) {
            NavigationRow(
                title = stringResource(AppR.string.backup_create_title),
                subtitle = stringResource(AppR.string.backup_create_subtitle),
                iconRes = R.drawable.lucide_ic_download,
                onClick = {
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    createLauncher.launch("CassetteCat_Backup_$date.json")
                }
            )
            NavigationRow(
                title = stringResource(AppR.string.backup_restore_title),
                subtitle = stringResource(AppR.string.backup_restore_subtitle),
                iconRes = R.drawable.lucide_ic_upload,
                onClick = { openLauncher.launch(arrayOf("*/*")) }
            )
        }

        SettingsSection(title = stringResource(AppR.string.backup_listening_section)) {
            val date = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
            NavigationRow(
                title = stringResource(AppR.string.backup_export_csv_title),
                subtitle = stringResource(AppR.string.backup_export_csv_subtitle),
                iconRes = R.drawable.lucide_ic_file_spreadsheet,
                onClick = { csvLauncher.launch("CassetteCat_Listening_Record_$date.csv") }
            )
            NavigationRow(
                title = stringResource(AppR.string.backup_export_listenbrainz_title),
                subtitle = stringResource(AppR.string.backup_export_listenbrainz_subtitle),
                iconRes = R.drawable.lucide_ic_file_text,
                onClick = { jsonlLauncher.launch("CassetteCat_Listening_Record_$date.jsonl") }
            )
        }

        if (desktopState.address != null && !desktopState.offlineBlackout) {
            SettingsSection(title = stringResource(AppR.string.backup_computer_section)) {
                NavigationRow(
                    title = stringResource(AppR.string.backup_computer_create_title),
                    subtitle = desktopState.lastBackupAtMs?.let {
                        stringResource(AppR.string.backup_computer_last, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)))
                    } ?: stringResource(AppR.string.backup_computer_never),
                    iconRes = R.drawable.lucide_ic_monitor,
                    onClick = {
                        scope.launch {
                            val saved = withContext(NonCancellable) {
                                runCatching { desktopRemote.backUp(backupRepository::createBackup) }.getOrDefault(false)
                            }
                            resultMessage = if (saved) computerBackupDoneMessage else computerBackupFailedMessage
                        }
                    }
                )
                NavigationRow(
                    title = stringResource(AppR.string.backup_computer_restore_title),
                    subtitle = stringResource(AppR.string.backup_computer_restore_subtitle),
                    iconRes = R.drawable.lucide_ic_upload,
                    onClick = {
                        scope.launch {
                            val text = desktopRemote.downloadBackup()
                            if (text == null) resultMessage = computerRestoreUnavailableMessage else backupToRestore = text
                        }
                    }
                )
            }
        }
        Spacer(Modifier.height(listBottomPadding + 16.dp))
    }

    if (backupToRestore != null) {
        AppDialog(
            title = stringResource(AppR.string.backup_restore_confirm_title),
            message = listOfNotNull(
                stringResource(AppR.string.backup_restore_confirm_message),
                stringResource(AppR.string.backup_restore_other_server).takeIf { changesServer }
            ).joinToString("\n\n"),
            onDismiss = { backupToRestore = null },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.action_restore),
            confirmStyle = PillStyle.DESTRUCTIVE,
            onConfirm = {
                val text = backupToRestore
                backupToRestore = null
                if (text != null) {
                    scope.launch {
                        val result = backupRepository.restoreBackup(text)
                        resultMessage = when (val failure = result.exceptionOrNull()) {
                            null -> if (result.getOrThrow()) blackoutKeptMessage else restoreSuccessMessage
                            is SecurityException -> musicAccessMessage
                            is RestorePutBackException -> when {
                                !failure.complete -> notPutBackMessage
                                failure.downloadsGone -> downloadsGoneMessage
                                else -> putBackMessage
                            }
                            else -> restoreFailedMessage
                        }
                    }
                }
            }
        )
    }

    val message = resultMessage
    if (message != null) {
        AppDialog(
            title = stringResource(AppR.string.backup_title),
            message = message,
            onDismiss = { resultMessage = null },
            confirmLabel = stringResource(AppR.string.action_ok)
        )
    }
}

/** Writes the listening record to a file picked on the screen, and holds whether it was written until that's shown. */
class ListeningExportViewModel(application: Application) : AndroidViewModel(application) {
    private val _exported = MutableStateFlow<Boolean?>(null)
    val exported: StateFlow<Boolean?> = _exported.asStateFlow()

    fun export(uri: Uri, write: (List<Listen>, Writer) -> Unit) {
        viewModelScope.launch {
            // A full disk or a revoked file can fail the write or its close halfway, not only the open, and reading the
            // log for the first time can fail too.
            _exported.value = try {
                val listens = ListeningStatsRepository(getApplication()).listens.first()
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { write(listens, it) } != null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
    }

    fun exportShown() {
        _exported.value = null
    }
}

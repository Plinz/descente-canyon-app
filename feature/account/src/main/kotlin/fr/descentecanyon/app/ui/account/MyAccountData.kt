package fr.descentecanyon.app.ui.account

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.design.LocalDcColors
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Export, import and removal of the logbook and the memos; the files are chosen by the system's picker. */
internal class AccountDataActions(val exportJson: () -> Unit, val exportCsv: () -> Unit, val importFile: () -> Unit)

@Composable
internal fun rememberAccountDataActions(viewModel: MyAccountViewModel): AccountDataActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(JSON_MIME)) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch { viewModel.onExportWritten(context.contentResolver.writeText(uri, viewModel.exportJson())) }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(CSV_MIME)) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch { viewModel.onExportWritten(context.contentResolver.writeText(uri, viewModel.exportLogbookCsv())) }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch { viewModel.importFile(context.contentResolver.readText(uri).orEmpty()) }
    }
    return AccountDataActions(
        exportJson = { exportJson.launch("descente-canyon-${LocalDate.now()}.json") },
        exportCsv = { exportCsv.launch("descente-canyon-carnet-${LocalDate.now()}.csv") },
        importFile = { importFile.launch(arrayOf(JSON_MIME, "text/plain", "application/octet-stream")) },
    )
}

@Composable
internal fun AccountDataSection(actions: AccountDataActions, onClearData: () -> Unit) {
    AccountSection(stringResource(R.string.account_section_data)) {
        AccountRow(
            icon = Icons.Default.FileDownload,
            title = stringResource(R.string.account_data_export_json),
            subtitle = stringResource(R.string.account_data_export_json_hint),
            onClick = actions.exportJson,
        )
        AccountRow(
            icon = Icons.Default.TableChart,
            title = stringResource(R.string.account_data_export_csv),
            subtitle = stringResource(R.string.account_data_export_csv_hint),
            onClick = actions.exportCsv,
        )
        AccountRow(
            icon = Icons.Default.FileUpload,
            title = stringResource(R.string.account_data_import),
            subtitle = stringResource(R.string.account_data_import_hint),
            onClick = actions.importFile,
        )
        AccountRow(
            icon = Icons.Default.DeleteOutline,
            title = stringResource(R.string.account_data_clear),
            onClick = onClearData,
        )
        Text(
            stringResource(R.string.account_data_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
}

@Composable
internal fun ClearDataDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.account_data_clear)) },
        text = { Text(stringResource(R.string.account_data_clear_confirm)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.account_data_clear_action), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private suspend fun ContentResolver.writeText(uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
    runCatching { openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false)
}

private suspend fun ContentResolver.readText(uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching { openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
}

private const val JSON_MIME = "application/json"
private const val CSV_MIME = "text/csv"

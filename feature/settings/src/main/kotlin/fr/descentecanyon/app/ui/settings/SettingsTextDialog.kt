package fr.descentecanyon.app.ui.settings

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R

internal enum class SettingsDialog {
    DATA_SOURCES,
    LICENSES,
    PRIVACY,
}

@Composable
internal fun SettingsTextDialog(dialog: SettingsDialog, hasServer: Boolean, onDismiss: () -> Unit) {
    val title = when (dialog) {
        SettingsDialog.DATA_SOURCES -> stringResource(R.string.settings_data_sources)
        SettingsDialog.LICENSES -> stringResource(R.string.settings_licenses)
        SettingsDialog.PRIVACY -> stringResource(R.string.settings_privacy)
    }
    val body = when (dialog) {
        SettingsDialog.DATA_SOURCES -> stringResource(R.string.settings_data_sources_body) +
            if (hasServer) {
                "\n" + stringResource(R.string.settings_data_sources_tracks) + "\n" +
                    stringResource(R.string.settings_data_sources_app_canyons)
            } else {
                ""
            }

        SettingsDialog.LICENSES -> stringResource(R.string.settings_licenses_intro) + "\n\n" +
            OPEN_SOURCE_LIBRARIES.joinToString("\n") { "• $it" }

        SettingsDialog.PRIVACY -> stringResource(R.string.settings_privacy_body) +
            if (hasServer) "\n\n" + stringResource(R.string.settings_privacy_server) else ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

/** Main libraries shipped in the app and their licenses. */
private val OPEN_SOURCE_LIBRARIES = listOf(
    "Android Jetpack (Compose, Room, WorkManager, Navigation, DataStore…) — Apache 2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization — Apache 2.0",
    "Dagger Hilt — Apache 2.0",
    "OkHttp — Apache 2.0",
    "Coil — Apache 2.0",
    "jsoup — MIT",
    "MapLibre Native — BSD 2-Clause",
    "Noto Sans (map labels) — SIL Open Font License 1.1",
    "Google Play services Location — Android SDK License",
)

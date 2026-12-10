package fr.descentecanyon.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AppServerState
import fr.descentecanyon.app.domain.model.CatalogSource
import fr.descentecanyon.app.ui.design.LocalDcColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The app's server: switch, mobile data for catalogs, catalog in use, last check. */
@Composable
internal fun ColumnScope.ServerSettings(
    state: AppServerState,
    isChecking: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onMobileDataChange: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }
    val dateTimeFormat =
        remember(locale) { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale) }
    fun Instant.date(): String = dateFormat.format(atZone(ZoneId.systemDefault()))
    fun Instant.dateTime(): String = dateTimeFormat.format(atZone(ZoneId.systemDefault()))

    SettingsSwitchRow(
        title = stringResource(R.string.settings_server_enabled),
        subtitle = stringResource(R.string.settings_server_enabled_hint),
        checked = state.isEnabled,
        onCheckedChange = onEnabledChange,
    )
    SettingsSwitchRow(
        title = stringResource(R.string.settings_server_mobile_data),
        subtitle = stringResource(R.string.settings_server_mobile_data_hint),
        checked = state.catalogOnMobileData,
        enabled = state.isEnabled,
        onCheckedChange = onMobileDataChange,
    )
    val catalog = state.catalog
    catalog.dataVersion?.let { version ->
        Text(
            text = if (catalog.source == CatalogSource.SERVER) {
                stringResource(R.string.settings_server_catalog_server, version.date())
            } else {
                stringResource(R.string.settings_server_catalog_app, version.date())
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    catalog.pendingDataVersion?.let { version ->
        Text(
            text = stringResource(R.string.settings_server_catalog_pending, version.date()),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
        )
    }
    if (state.isEnabled) {
        Text(
            text = state.lastCheckedAt?.let { stringResource(R.string.settings_server_last_check, it.dateTime()) }
                ?: stringResource(R.string.settings_server_never_checked),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
        )
        if (state.lastCheckFailed) {
            Text(
                text = stringResource(R.string.settings_server_check_failed),
                style = MaterialTheme.typography.bodySmall,
                color = LocalDcColors.current.textSecondary,
            )
        }
        TextButton(onClick = onCheckNow, enabled = !isChecking) {
            Text(stringResource(R.string.settings_server_check_now))
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

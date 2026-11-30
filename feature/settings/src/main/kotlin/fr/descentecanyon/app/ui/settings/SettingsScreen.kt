package fr.descentecanyon.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Source
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AppServerState
import fr.descentecanyon.app.domain.model.CatalogSource
import fr.descentecanyon.app.domain.model.OfflineMapArea
import fr.descentecanyon.app.domain.model.ThemeMode
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.common.startActivitySafely
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import fr.descentecanyon.app.ui.onboarding.LocalOnboarding
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenFeedback: () -> Unit = {},
    onOpenTour: () -> Unit = {},
    onOpenWhatsNew: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val contentWidth = rememberDcContentWidth()
    val horizontalPadding = rememberDcScreenHorizontalPadding()
    var openDialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    val versionName = remember(context) { context.appVersionName() }

    openDialog?.let { dialog ->
        SettingsTextDialog(dialog = dialog, hasServer = uiState.server.isConfigured, onDismiss = { openDialog = null })
    }

    Scaffold(
        containerColor = LocalDcColors.current.backgroundBase,
        topBar = {
            CompactAppBar(
                title = stringResource(R.string.settings_title),
                navigation = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .width(contentWidth)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SettingsSection(title = stringResource(R.string.settings_section_appearance)) {
                        ThemeModeDropdown(selected = uiState.themeMode, onSelected = viewModel::setThemeMode)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    item {
                        SettingsSection(title = stringResource(R.string.settings_section_language)) {
                            SettingsLinkRow(
                                icon = Icons.Default.Language,
                                title = stringResource(R.string.settings_language_app),
                                subtitle = context.currentLanguageName(),
                                onClick = { context.openAppLocaleSettings() },
                            )
                        }
                    }
                }
                item {
                    SettingsSection(title = stringResource(R.string.settings_section_notifications)) {
                        SettingsLinkRow(
                            icon = Icons.Default.Notifications,
                            title = stringResource(R.string.settings_notifications_system),
                            subtitle = stringResource(R.string.settings_notifications_system_hint),
                            onClick = { context.openAppNotificationSettings() },
                        )
                    }
                }
                item {
                    SettingsSection(title = stringResource(R.string.settings_section_offline)) {
                        uiState.catalogSize?.let { size ->
                            Text(
                                text = pluralStringResource(R.plurals.settings_offline_catalog, size, size),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_offline_refresh),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalDcColors.current.textSecondary,
                        )
                        if (uiState.server.mapTilesAvailable) {
                            OfflineMapsList(areas = uiState.offlineMaps, onDelete = viewModel::deleteOfflineMap)
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    item {
                        SettingsSection(title = stringResource(R.string.settings_section_links)) {
                            LinkHandlingRow()
                        }
                    }
                }
                if (uiState.server.isConfigured) {
                    item {
                        SettingsSection(title = stringResource(R.string.settings_section_server)) {
                            ServerSettings(
                                state = uiState.server,
                                isChecking = uiState.isCheckingServer,
                                onEnabledChange = viewModel::setServerEnabled,
                                onMobileDataChange = viewModel::setCatalogOnMobileData,
                                onCheckNow = viewModel::checkServerNow,
                            )
                        }
                    }
                }
                item {
                    SettingsSection(title = stringResource(R.string.settings_section_help)) {
                        if (uiState.server.feedbackAvailable) {
                            Box(modifier = Modifier.testTag(TestTags.SETTINGS_FEEDBACK)) {
                                SettingsLinkRow(
                                    icon = Icons.Default.Feedback,
                                    title = stringResource(R.string.feedback_title),
                                    subtitle = stringResource(R.string.account_feedback_hint),
                                    onClick = onOpenFeedback,
                                )
                            }
                        }
                        Box(modifier = Modifier.testTag(TestTags.SETTINGS_TOUR)) {
                            SettingsLinkRow(
                                icon = Icons.Default.AutoStories,
                                title = stringResource(R.string.settings_tour),
                                subtitle = stringResource(R.string.settings_tour_hint),
                                onClick = onOpenTour,
                            )
                        }
                        Box(modifier = Modifier.testTag(TestTags.SETTINGS_WHATS_NEW)) {
                            SettingsLinkRow(
                                icon = Icons.Default.NewReleases,
                                title = stringResource(R.string.settings_whats_new),
                                subtitle = stringResource(R.string.settings_whats_new_hint),
                                onClick = onOpenWhatsNew,
                            )
                        }
                        val onboarding = LocalOnboarding.current
                        val replayed = stringResource(R.string.settings_replay_hints_done)
                        Box(modifier = Modifier.testTag(TestTags.SETTINGS_REPLAY_HINTS)) {
                            SettingsLinkRow(
                                icon = Icons.Default.Lightbulb,
                                title = stringResource(R.string.settings_replay_hints),
                                subtitle = stringResource(R.string.settings_replay_hints_hint),
                                onClick = {
                                    onboarding.replayHints()
                                    Toast.makeText(context, replayed, Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }
                item {
                    SettingsSection(title = stringResource(R.string.settings_section_about)) {
                        SettingsLinkRow(
                            icon = Icons.Default.Info,
                            title = stringResource(R.string.settings_version),
                            subtitle = versionName,
                            onClick = null,
                        )
                        Text(
                            text = stringResource(R.string.settings_unofficial),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalDcColors.current.textSecondary,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                        SettingsLinkRow(
                            icon = Icons.Default.Public,
                            title = stringResource(R.string.settings_website),
                            subtitle = stringResource(R.string.settings_website_hint),
                            trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                            onClick = { context.openUrl(SITE_URL) },
                        )
                        SettingsLinkRow(
                            icon = Icons.Default.Source,
                            title = stringResource(R.string.settings_data_sources),
                            onClick = { openDialog = SettingsDialog.DATA_SOURCES },
                        )
                        SettingsLinkRow(
                            icon = Icons.Default.Code,
                            title = stringResource(R.string.settings_licenses),
                            onClick = { openDialog = SettingsDialog.LICENSES },
                        )
                        SettingsLinkRow(
                            icon = Icons.Default.PrivacyTip,
                            title = stringResource(R.string.settings_privacy),
                            onClick = { openDialog = SettingsDialog.PRIVACY },
                        )
                    }
                }
            }
        }
    }
}

private enum class SettingsDialog {
    DATA_SOURCES,
    LICENSES,
    PRIVACY,
}

/** The canyon maps kept on the phone, with their size; each can be removed. */
@Composable
private fun OfflineMapsList(areas: List<OfflineMapArea>, onDelete: (Int) -> Unit) {
    val context = LocalContext.current
    Text(
        text = stringResource(R.string.settings_offline_maps_title),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 8.dp),
    )
    if (areas.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_offline_maps_empty),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
        )
        return
    }
    Text(
        text = stringResource(R.string.settings_offline_maps_total, Formatter.formatShortFileSize(context, areas.sumOf { it.sizeBytes })),
        style = MaterialTheme.typography.bodySmall,
        color = LocalDcColors.current.textSecondary,
    )
    areas.forEach { area ->
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = area.name, style = MaterialTheme.typography.bodyMedium)
                val status = when {
                    area.complete -> Formatter.formatShortFileSize(context, area.sizeBytes)
                    area.failed -> stringResource(R.string.map_offline_failed)
                    else -> stringResource(R.string.map_offline_progress, (area.progress * 100).roundToInt())
                }
                val detail = if (area.forOuting) "$status · ${stringResource(R.string.settings_offline_map_outing)}" else status
                Text(text = detail, style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary)
            }
            IconButton(onClick = { onDelete(area.canyonId) }) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.settings_offline_map_delete, area.name))
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 8.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 8.dp), content = content)
        }
    }
}

/** The theme in one line: the choice shown, the others in a menu. */
@Composable
private fun ThemeModeDropdown(selected: ThemeMode, onSelected: (ThemeMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SettingsLinkRow(
            icon = Icons.Default.Palette,
            title = stringResource(R.string.settings_theme_title),
            subtitle = themeModeLabel(selected),
            onClick = { expanded = true },
            trailingIcon = Icons.Default.ArrowDropDown,
        )
        DcDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ThemeMode.entries.forEach { mode ->
                DcDropdownMenuItem(
                    text = themeModeLabel(mode),
                    isSelected = mode == selected,
                    onClick = {
                        expanded = false
                        onSelected(mode)
                    },
                )
            }
        }
    }
}

@Composable
private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
    ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
}

@Composable
private fun SettingsLinkRow(
    icon: ImageVector,
    title: String,
    onClick: (() -> Unit)?,
    subtitle: String? = null,
    trailingIcon: ImageVector? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = LocalDcColors.current.textSecondary)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary)
            }
        }
        if (trailingIcon != null) {
            Icon(trailingIcon, contentDescription = null, tint = LocalDcColors.current.textMuted)
        }
    }
}

@Composable
private fun SettingsTextDialog(dialog: SettingsDialog, hasServer: Boolean, onDismiss: () -> Unit) {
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

/** Which links open here: read again when the person comes back from the system settings. */
@Composable
private fun LinkHandlingRow() {
    val context = LocalContext.current
    var blocked by remember { mutableStateOf(context.domainsOpenedInBrowser()) }
    LifecycleResumeEffect(Unit) {
        blocked = context.domainsOpenedInBrowser()
        onPauseOrDispose {}
    }
    SettingsLinkRow(
        icon = Icons.Default.Link,
        title = stringResource(R.string.settings_links_open),
        subtitle = if (blocked.isEmpty()) {
            stringResource(R.string.settings_links_all_here)
        } else {
            stringResource(R.string.settings_links_in_browser, blocked.joinToString(", "))
        },
        onClick = { context.openLinkSettings() },
        trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
    )
}

private fun Context.appVersionName(): String = runCatching {
    packageManager.getPackageInfo(packageName, 0).versionName
}.getOrNull().orEmpty()

private fun Context.currentLanguageName(): String {
    val locale = resources.configuration.locales[0]
    return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
}

private fun Context.openAppNotificationSettings() {
    startActivitySafely(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
}

private fun Context.openAppLocaleSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        startActivitySafely(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", packageName, null)))
    }
}

private const val SITE_URL = "https://www.descente-canyon.com"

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

/** The app's server: switch, mobile data for catalogs, catalog in use, last check. */
@Composable
private fun ColumnScope.ServerSettings(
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

package fr.descentecanyon.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.common.startActivitySafely
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding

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
                    HelpSection(
                        hasFeedback = uiState.server.feedbackAvailable,
                        onOpenFeedback = onOpenFeedback,
                        onOpenTour = onOpenTour,
                        onOpenWhatsNew = onOpenWhatsNew,
                    )
                }
                item {
                    AboutSection(versionName = versionName, onOpenDialog = { openDialog = it })
                }
            }
        }
    }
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

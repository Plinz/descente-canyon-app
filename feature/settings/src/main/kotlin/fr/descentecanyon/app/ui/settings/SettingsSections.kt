package fr.descentecanyon.app.ui.settings

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Source
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.OfflineMapArea
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.onboarding.LocalOnboarding
import fr.descentecanyon.app.ui.test.TestTags
import kotlin.math.roundToInt

@Composable
internal fun HelpSection(hasFeedback: Boolean, onOpenFeedback: () -> Unit, onOpenTour: () -> Unit, onOpenWhatsNew: () -> Unit) {
    val context = LocalContext.current
    SettingsSection(title = stringResource(R.string.settings_section_help)) {
        if (hasFeedback) {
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

@Composable
internal fun AboutSection(versionName: String, onOpenDialog: (SettingsDialog) -> Unit) {
    val context = LocalContext.current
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
            onClick = { onOpenDialog(SettingsDialog.DATA_SOURCES) },
        )
        SettingsLinkRow(
            icon = Icons.Default.Code,
            title = stringResource(R.string.settings_licenses),
            onClick = { onOpenDialog(SettingsDialog.LICENSES) },
        )
        SettingsLinkRow(
            icon = Icons.Default.PrivacyTip,
            title = stringResource(R.string.settings_privacy),
            onClick = { onOpenDialog(SettingsDialog.PRIVACY) },
        )
    }
}

/** The canyon maps kept on the phone, with their size; each can be removed. */
@Composable
internal fun OfflineMapsList(areas: List<OfflineMapArea>, onDelete: (Int) -> Unit) {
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

/** Which links open here: read again when the person comes back from the system settings. */
@Composable
internal fun LinkHandlingRow() {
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

private const val SITE_URL = "https://www.descente-canyon.com"

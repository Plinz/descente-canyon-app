package fr.descentecanyon.app.ui.outing

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.common.needsExactAlarmPermission
import fr.descentecanyon.app.ui.common.needsNotificationPermission
import fr.descentecanyon.app.ui.common.openExactAlarmSettings
import fr.descentecanyon.app.ui.test.TestTags

/**
 * The permissions the reminders of a planned outing need (notifications, exact alarms), explained once
 * before Android asks; and the dialogs that go with them. Returns what the "Confirm" action calls: it
 * confirms the outing, after the explanation when a permission is missing.
 *
 * [confirmTracking] tells the user where the tracking stands, [onConfirm] confirms the outing, and
 * [onAddedToStayShown] / [onAddedFromLinkShown] consume the events of the state.
 */
@Composable
internal fun rememberPlanActivation(
    state: OutingPlanUiState,
    confirmTracking: () -> Unit,
    onConfirm: () -> Unit,
    onAddedToStayShown: () -> Unit,
    onAddedFromLinkShown: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    // Explained once before Android asks: the notifications, then the exact alarms (its settings page).
    var showPermissionPrimer by rememberSaveable { mutableStateOf(false) }

    /** The primer comes for an outing planned already (a day of a stay): Continue only asks for the permissions. */
    var primerForPlanned by rememberSaveable { mutableStateOf(false) }
    var exactAlarmsAfterNotifications by rememberSaveable { mutableStateOf(false) }
    var exactAlarmsExplained by rememberSaveable { mutableStateOf(false) }
    val activationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        confirmTracking()
        if (exactAlarmsAfterNotifications) {
            exactAlarmsAfterNotifications = false
            if (context.needsExactAlarmPermission()) context.openExactAlarmSettings()
        }
    }

    fun activate() {
        if (context.needsNotificationPermission() || context.needsExactAlarmPermission()) {
            showPermissionPrimer = true
            return
        }
        onConfirm()
        confirmTracking()
    }

    fun activateAfterPrimer(withPermissions: Boolean) {
        showPermissionPrimer = false
        exactAlarmsExplained = true
        if (!primerForPlanned) onConfirm()
        primerForPlanned = false
        when {
            !withPermissions -> confirmTracking()

            context.needsNotificationPermission() -> {
                exactAlarmsAfterNotifications = context.needsExactAlarmPermission()
                activationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            else -> {
                confirmTracking()
                if (context.needsExactAlarmPermission()) context.openExactAlarmSettings()
            }
        }
    }
    if (showPermissionPrimer) {
        PermissionPrimerDialog(
            onContinue = { activateAfterPrimer(withPermissions = true) },
            onLater = { activateAfterPrimer(withPermissions = false) },
            onDismiss = { showPermissionPrimer = false },
        )
    }

    // Once the outing becomes planned (confirmed, plan sent, day of a stay), the reminders have to come
    // on time even when the phone sleeps: "Alarms and reminders" is asked for, with the reason.
    var askExactAlarms by rememberSaveable { mutableStateOf(false) }
    var wasPlanned by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val isPlanned = state.savedOuting != null
    // Both read here, not in the effect: the effect then sees two values of the same state, never "loaded"
    // from a newer one with "not planned" from the one drawn. Opening a planned outing must not ask.
    val planLoading = state.isLoading
    LaunchedEffect(isPlanned, planLoading) {
        if (planLoading) return@LaunchedEffect
        if (wasPlanned == false && isPlanned && context.needsExactAlarmPermission() && !exactAlarmsExplained) askExactAlarms = true
        wasPlanned = isPlanned
    }
    if (askExactAlarms) {
        ExactAlarmDialog(
            onAllow = {
                askExactAlarms = false
                context.openExactAlarmSettings()
            },
            onDismiss = { askExactAlarms = false },
        )
    }

    // A canyon given to a day of a stay is planned: as for a confirmed outing, the permissions are
    // explained, then asked for.
    LaunchedEffect(state.addedToStay) {
        if (!state.addedToStay) return@LaunchedEffect
        onAddedToStayShown()
        if (context.needsNotificationPermission() || context.needsExactAlarmPermission()) {
            exactAlarmsExplained = true
            primerForPlanned = true
            showPermissionPrimer = true
        } else {
            confirmTracking()
        }
    }

    // Added from someone's link and planned: the reminders need their permissions, as for a confirmed outing.
    LaunchedEffect(state.addedFromLink) {
        if (!state.addedFromLink) return@LaunchedEffect
        onAddedFromLinkShown()
        if (context.needsNotificationPermission() || context.needsExactAlarmPermission()) {
            exactAlarmsExplained = true
            primerForPlanned = true
            showPermissionPrimer = true
        } else {
            confirmTracking()
        }
    }
    return ::activate
}

@Composable
private fun PermissionPrimerDialog(onContinue: () -> Unit, onLater: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.outing_permissions_title)) },
        text = { Text(stringResource(R.string.outing_permissions_body)) },
        confirmButton = {
            TextButton(onClick = onContinue, modifier = Modifier.testTag(TestTags.OUTING_PERMISSIONS_CONTINUE)) {
                Text(stringResource(R.string.outing_permissions_continue))
            }
        },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.outing_permissions_later)) } },
    )
}

@Composable
private fun ExactAlarmDialog(onAllow: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.outing_exact_alarm_title)) },
        text = { Text(stringResource(R.string.outing_exact_alarm_body)) },
        confirmButton = { TextButton(onClick = onAllow) { Text(stringResource(R.string.outing_exact_alarm_allow)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.outing_exact_alarm_later)) } },
    )
}

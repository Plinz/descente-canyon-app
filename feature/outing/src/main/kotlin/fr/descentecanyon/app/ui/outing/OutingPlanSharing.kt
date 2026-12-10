package fr.descentecanyon.app.ui.outing

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.ui.common.LocalAppLinks
import fr.descentecanyon.app.ui.common.needsNotificationPermission
import fr.descentecanyon.app.ui.test.TestTags

/** The ways the plan hands a message over to the messaging apps. */
internal class PlanSharing(
    /** Opens the chooser with [message]. */
    val share: (message: String) -> Unit,
    /** A new alert time for the relative: shared, then asked about on the way back from the messaging app. */
    val shareNewAlertTime: (message: String) -> Unit,
    /** A message of the "Notify" sheet, ready: a relative counts on it, the others just receive it. */
    val sendMessage: (audience: MessageAudience, message: String) -> Unit,
)

/**
 * Sharing of the messages of the plan, with the notification permission asked before a plan is sent to
 * the relative (it plans the outing), and the question that follows a new alert time.
 * [onRelativeInformed] tells the outing that the relative has the plan.
 */
@Composable
internal fun rememberPlanSharing(state: OutingPlanUiState, onRelativeInformed: () -> Unit): PlanSharing {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.outing_message_share_title)
    var pendingShare by rememberSaveable { mutableStateOf<String?>(null) }
    fun share(message: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
        context.startActivity(Intent.createChooser(intent, shareTitle))
    }
    val sharePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingShare?.let(::share)
        pendingShare = null
    }

    // A new alert time sent to the relative: asked on the way back from the messaging app, since in
    // a canyon the message may never leave. Until then the relative keeps the time last confirmed.
    var askNewAlertSent by rememberSaveable { mutableStateOf(false) }
    fun shareNewAlertTime(message: String) {
        askNewAlertSent = true
        share(message)
    }
    if (askNewAlertSent) {
        NewAlertSentDialog(
            onSent = {
                askNewAlertSent = false
                onRelativeInformed()
            },
            onDismiss = { askNewAlertSent = false },
        )
    }

    fun sendMessage(audience: MessageAudience, message: String) {
        if (audience == MessageAudience.RELATIVE && state.alertChangedSinceInformed) {
            // A new time for a relative who has an older one: kept as told until the message left.
            shareNewAlertTime(message)
            return
        }
        if (audience == MessageAudience.RELATIVE) {
            // The relative counts on its alert time: sending the plan plans the outing, so the app
            // reminds the user at the return and keeps the emergency screen at hand.
            val wasPlanned = state.savedOuting != null
            onRelativeInformed()
            if (!wasPlanned && context.needsNotificationPermission()) {
                pendingShare = message
                sharePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        share(message)
    }
    return PlanSharing(share = ::share, shareNewAlertTime = ::shareNewAlertTime, sendMessage = ::sendMessage)
}

/**
 * A link made for a message, to send alone, or to show as a QR code: used as soon as the state has it,
 * and the dialogs of the wait and of the code.
 */
@Composable
internal fun PlanPreparedLink(state: OutingPlanUiState, sharing: PlanSharing, snackbarHostState: SnackbarHostState, onHandled: () -> Unit) {
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val appLinks = LocalAppLinks.current
    var qrLink by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.preparedLink) {
        val prepared = state.preparedLink ?: return@LaunchedEffect
        onHandled()
        when (val use = prepared.use) {
            is LinkUse.Message -> sharing.sendMessage(
                use.audience,
                notifyMessage(state, use.audience, use.sections, resources, locale, appLinks, prepared.url),
            )

            is LinkUse.Share -> sharing.share(linkShareText(resources, state, prepared.url, use.asRoute, locale))

            is LinkUse.Qr -> qrLink = prepared.url

            LinkUse.Refresh -> snackbarHostState.showSnackbar(resources.getString(R.string.outing_link_updated))
        }
    }
    if (state.preparingLink != null) PreparingLinkDialog()
    qrLink?.let { link -> OutingQrDialog(link = link, title = state.title.orEmpty(), onDismiss = { qrLink = null }) }
}

@Composable
private fun NewAlertSentDialog(onSent: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.outing_alert_sent_title)) },
        text = { Text(stringResource(R.string.outing_alert_sent_body)) },
        confirmButton = {
            TextButton(onClick = onSent, modifier = Modifier.testTag(TestTags.OUTING_ALERT_SENT_CONFIRM)) {
                Text(stringResource(R.string.outing_alert_sent_yes))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.outing_alert_sent_not_yet)) } },
    )
}

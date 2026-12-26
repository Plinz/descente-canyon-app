package fr.descentecanyon.app.ui.outing

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.domain.model.MessageSection
import fr.descentecanyon.app.ui.common.LocalAppLinks
import fr.descentecanyon.app.ui.design.DcDatePickerDialog
import java.time.LocalDateTime

/** What opens over the plan: one sheet or dialog at a time. */
internal enum class PlanOverlay {
    CANYONS,
    DAY,
    DEPARTURE,
    GROUP,
    ALERT_MARGIN,
    NOTIFY,
    BAG,
    DELETE,
    SHARE_LINK,
    TIMES,
    CONDITIONS,
    DECISION,
}

/**
 * The sheet or dialog of the plan that [overlay] names, if any; [onDismiss] closes it. The choices go to
 * [viewModel], the messages to [sharing].
 */
@Composable
internal fun PlanOverlays(
    overlay: PlanOverlay?,
    state: OutingPlanUiState,
    canyonPicker: CanyonPickerState,
    notifyAudience: MessageAudience,
    viewModel: OutingPlanViewModel,
    sharing: PlanSharing,
    onDismiss: () -> Unit,
    onOpenCanyon: (canyonId: Int) -> Unit,
    onManagePlaces: () -> Unit,
    moment: OutingMoment,
    now: LocalDateTime,
    doubts: Set<DecisionDoubt>,
    onToggleDoubt: (DecisionDoubt) -> Unit,
    onOpenOverlay: (PlanOverlay) -> Unit,
    onGiveUp: () -> Unit,
    onOpenEmergency: () -> Unit,
) {
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val appLinks = LocalAppLinks.current
    when (overlay) {
        PlanOverlay.CANYONS -> CanyonsSheet(
            state = state,
            picker = canyonPicker,
            onDismiss = onDismiss,
            onSearch = viewModel::searchCanyons,
            onClosePicker = viewModel::closeCanyonPicker,
            onAdd = viewModel::addCanyon,
            onRemove = viewModel::removeCanyon,
            onLinkSelected = viewModel::selectLink,
            onOpenCanyon = { canyonId ->
                onDismiss()
                onOpenCanyon(canyonId)
            },
        )

        PlanOverlay.DAY -> DcDatePickerDialog(
            initialDate = state.choices.date,
            onDateSelected = viewModel::selectDate,
            onDismiss = onDismiss,
            minDate = state.today,
        )

        PlanOverlay.DEPARTURE -> DepartureSheet(
            state = state,
            onDismiss = onDismiss,
            onPlaceSelected = viewModel::selectPlace,
            onDepartNow = viewModel::departNow,
            onTimeSelected = viewModel::selectAnchorTime,
            onManagePlaces = {
                onDismiss()
                onManagePlaces()
            },
            onSetManualDrive = viewModel::setManualDrive,
        )

        PlanOverlay.GROUP -> GroupSheet(
            state = state,
            onDismiss = onDismiss,
            onSizeSelected = viewModel::selectGroupSize,
            onLevelSelected = viewModel::selectGroupLevel,
            onShuttleSelected = viewModel::selectShuttle,
        )

        PlanOverlay.ALERT_MARGIN -> AlertMarginDialog(state = state, onMarginSelected = viewModel::selectAlertMargin, onDismiss = onDismiss)

        PlanOverlay.NOTIFY -> NotifySheet(
            state = state,
            initialAudience = notifyAudience,
            onDismiss = onDismiss,
            onNoteChanged = viewModel::setNote,
            onMeetAtPlaceChanged = viewModel::setMeetAtPlace,
            onSaveSections = viewModel::saveMessageSections,
            onSend = { audience, sections ->
                onDismiss()
                if (MessageSection.LINK in sections && appLinks.isConfigured) {
                    viewModel.prepareLink(LinkUse.Message(audience, sections))
                } else {
                    sharing.sendMessage(audience, notifyMessage(state, audience, sections, resources, locale, appLinks, null))
                }
            },
        )

        PlanOverlay.SHARE_LINK -> ShareLinkSheet(
            onDismiss = onDismiss,
            onSend = { asRoute ->
                onDismiss()
                viewModel.prepareLink(LinkUse.Share(asRoute))
            },
            onShowQr = { asRoute ->
                onDismiss()
                viewModel.prepareLink(LinkUse.Qr(asRoute))
            },
        )

        PlanOverlay.BAG -> BagDialog(
            state = state,
            onDismiss = onDismiss,
            onToggle = viewModel::toggleGear,
            onHide = viewModel::hideGear,
            onRemoveCustom = viewModel::removeCustomGear,
            onAdd = viewModel::addCustomGear,
            onRestore = viewModel::restoreSuggestedGear,
        )

        PlanOverlay.DELETE -> AlertDialog(
            onDismissRequest = onDismiss,
            text = { Text(stringResource(R.string.outing_cancel_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    onDismiss()
                    viewModel.deleteOuting()
                }) { Text(stringResource(R.string.outing_delete_action)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )

        PlanOverlay.TIMES -> TimesSheet(
            state = state,
            // Now is a mark of the day once in it.
            now = now.takeIf { moment != OutingMoment.PREPARATION },
            onOpen = onOpenOverlay,
            onAdjust = viewModel::adjustPhase,
            onDismiss = onDismiss,
        )

        PlanOverlay.CONDITIONS -> ConditionsSheet(state = state, onDismiss = onDismiss)

        PlanOverlay.DECISION -> DecisionSheet(
            state = state,
            initialMoment = moment,
            doubts = doubts,
            onToggle = onToggleDoubt,
            onOpenCanyon = { canyonId ->
                onDismiss()
                onOpenCanyon(canyonId)
            },
            onGiveUp = onGiveUp,
            onEmergency = {
                onDismiss()
                onOpenEmergency()
            },
            onDismiss = onDismiss,
        )

        null -> Unit
    }
}

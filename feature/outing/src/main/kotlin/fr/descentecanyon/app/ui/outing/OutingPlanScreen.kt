package fr.descentecanyon.app.ui.outing

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.model.AppLinks
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.domain.model.MessageSection
import fr.descentecanyon.app.ui.common.LocalAppLinks
import fr.descentecanyon.app.ui.common.needsExactAlarmPermission
import fr.descentecanyon.app.ui.common.needsNotificationPermission
import fr.descentecanyon.app.ui.common.openExactAlarmSettings
import fr.descentecanyon.app.ui.common.startActivitySafely
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.design.DcDatePickerDialog
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.launch

/** What opens over the plan: one sheet or dialog at a time. */
private enum class PlanOverlay { CANYONS, DAY, DEPARTURE, GROUP, ALERT_MARGIN, NOTIFY, BAG, DELETE, SHARE_LINK }

/**
 * The plan of an outing, answer first: the day, the departure and the group in three lines, the key
 * times and what may call the outing off, the details folded below; one action at the bottom
 * follows the outing from its confirmation to the return.
 */
@Composable
fun OutingPlanScreen(
    onBackClick: () -> Unit,
    onOpenEmergency: (Int) -> Unit,
    onReportFlow: (Int) -> Unit,
    onOpenCanyon: (canyonId: Int) -> Unit,
    onManagePlaces: () -> Unit,
    onOpenOutingSettings: () -> Unit,
    onOutingDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OutingPlanViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canyonPicker by viewModel.canyonPicker.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val appLinks = LocalAppLinks.current
    val timeFormatter = rememberTimeFormatter()
    val contentWidth = rememberDcContentWidth(maxWidth = 720.dp)
    var overlay by rememberSaveable { mutableStateOf<PlanOverlay?>(null) }
    var notifyAudience by rememberSaveable { mutableStateOf(MessageAudience.RELATIVE) }
    var detailExpanded by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    fun openNotify(audience: MessageAudience) {
        notifyAudience = audience
        overlay = PlanOverlay.NOTIFY
    }

    // The outing notifications (emergency access, end reminder) need the permission on Android 13+.
    fun confirmTracking() {
        val message = if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            resources.getString(R.string.outing_saved, state.latestBack?.toLocalTime()?.format(timeFormatter).orEmpty())
        } else {
            resources.getString(R.string.outing_notifications_disabled)
        }
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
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
        viewModel.confirm()
        confirmTracking()
    }

    fun activateAfterPrimer(withPermissions: Boolean) {
        showPermissionPrimer = false
        exactAlarmsExplained = true
        if (!primerForPlanned) viewModel.confirm()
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
        AlertDialog(
            onDismissRequest = { showPermissionPrimer = false },
            title = { Text(stringResource(R.string.outing_permissions_title)) },
            text = { Text(stringResource(R.string.outing_permissions_body)) },
            confirmButton = {
                TextButton(
                    onClick = { activateAfterPrimer(withPermissions = true) },
                    modifier = Modifier.testTag(TestTags.OUTING_PERMISSIONS_CONTINUE),
                ) { Text(stringResource(R.string.outing_permissions_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { activateAfterPrimer(withPermissions = false) }) {
                    Text(stringResource(R.string.outing_permissions_later))
                }
            },
        )
    }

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
        AlertDialog(
            onDismissRequest = { askExactAlarms = false },
            title = { Text(stringResource(R.string.outing_exact_alarm_title)) },
            text = { Text(stringResource(R.string.outing_exact_alarm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askExactAlarms = false
                    context.openExactAlarmSettings()
                }) { Text(stringResource(R.string.outing_exact_alarm_allow)) }
            },
            dismissButton = {
                TextButton(onClick = { askExactAlarms = false }) { Text(stringResource(R.string.outing_exact_alarm_later)) }
            },
        )
    }

    // A new alert time sent to the relative: asked on the way back from the messaging app, since in
    // a canyon the message may never leave. Until then the relative keeps the time last confirmed.
    var askNewAlertSent by rememberSaveable { mutableStateOf(false) }
    fun shareNewAlertTime(message: String) {
        askNewAlertSent = true
        share(message)
    }
    if (askNewAlertSent) {
        AlertDialog(
            onDismissRequest = { askNewAlertSent = false },
            title = { Text(stringResource(R.string.outing_alert_sent_title)) },
            text = { Text(stringResource(R.string.outing_alert_sent_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        askNewAlertSent = false
                        viewModel.markRelativeInformed()
                    },
                    modifier = Modifier.testTag(TestTags.OUTING_ALERT_SENT_CONFIRM),
                ) { Text(stringResource(R.string.outing_alert_sent_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askNewAlertSent = false }) { Text(stringResource(R.string.outing_alert_sent_not_yet)) }
            },
        )
    }

    // A canyon given to a day of a stay is planned: as for a confirmed outing, the permissions are
    // explained, then asked for.
    LaunchedEffect(state.addedToStay) {
        if (!state.addedToStay) return@LaunchedEffect
        viewModel.addedToStayShown()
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
        viewModel.addedFromLinkShown()
        if (context.needsNotificationPermission() || context.needsExactAlarmPermission()) {
            exactAlarmsExplained = true
            primerForPlanned = true
            showPermissionPrimer = true
        } else {
            confirmTracking()
        }
    }

    /** A message of the "Notify" sheet, ready: a relative counts on it, the others just receive it. */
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
            viewModel.markRelativeInformed()
            if (!wasPlanned && context.needsNotificationPermission()) {
                pendingShare = message
                sharePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        share(message)
    }

    // A link made for a message, to send alone, or to show as a QR code.
    var qrLink by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.preparedLink) {
        val prepared = state.preparedLink ?: return@LaunchedEffect
        viewModel.linkHandled()
        when (val use = prepared.use) {
            is LinkUse.Message -> sendMessage(
                use.audience,
                notifyMessage(state, use.audience, use.sections, resources, locale, appLinks, prepared.url),
            )

            is LinkUse.Share -> share(linkShareText(resources, state, prepared.url, use.asRoute, locale))

            is LinkUse.Qr -> qrLink = prepared.url

            LinkUse.Refresh -> snackbarHostState.showSnackbar(resources.getString(R.string.outing_link_updated))
        }
    }
    if (state.preparingLink != null) PreparingLinkDialog()
    qrLink?.let { link -> OutingQrDialog(link = link, title = state.title.orEmpty(), onDismiss = { qrLink = null }) }

    // A deleted outing has nothing left to show: back to the list of the outings.
    LaunchedEffect(state.deleted) {
        if (state.deleted) onOutingDeleted()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            CompactAppBar(
                title = state.title ?: stringResource(R.string.outing_plan_title),
                navigation = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // The topo of the canyon, read again while preparing; with several, the list of the day says which.
                    state.canyon?.canyon?.id?.let { canyonId ->
                        IconButton(
                            onClick = { if (state.nextCanyons.isEmpty()) onOpenCanyon(canyonId) else overlay = PlanOverlay.CANYONS },
                            modifier = Modifier.testTag(TestTags.OUTING_OPEN_SHEET),
                        ) {
                            Icon(Icons.Default.Description, contentDescription = stringResource(R.string.outing_open_sheet))
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.testTag(TestTags.OUTING_MENU)) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more_actions))
                        }
                        DcDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DcDropdownMenuItem(
                                text = stringResource(R.string.outing_notify_other),
                                icon = Icons.AutoMirrored.Filled.Send,
                                onClick = {
                                    menu = false
                                    openNotify(
                                        if (state.savedOuting?.relativeInformed ==
                                            true
                                        ) {
                                            MessageAudience.TEAM
                                        } else {
                                            MessageAudience.RELATIVE
                                        },
                                    )
                                },
                            )
                            if (appLinks.isConfigured) {
                                DcDropdownMenuItem(
                                    text = stringResource(R.string.outing_link_share_action),
                                    icon = Icons.Default.Link,
                                    onClick = {
                                        menu = false
                                        overlay = PlanOverlay.SHARE_LINK
                                    },
                                    modifier = Modifier.testTag(TestTags.OUTING_LINK_MENU),
                                )
                            }
                            DcDropdownMenuItem(
                                text = stringResource(R.string.outing_calendar_action),
                                icon = Icons.Default.CalendarMonth,
                                onClick = {
                                    menu = false
                                    addToCalendar(context, state, locale, appLinks)
                                },
                            )
                            DcDropdownMenuItem(
                                text = stringResource(R.string.outing_settings_title),
                                icon = Icons.Default.Tune,
                                onClick = {
                                    menu = false
                                    onOpenOutingSettings()
                                },
                            )
                            if (state.savedOuting != null) {
                                DcDropdownMenuItem(
                                    text = stringResource(R.string.outing_delete_action),
                                    icon = Icons.Default.Delete,
                                    onClick = {
                                        menu = false
                                        overlay = PlanOverlay.DELETE
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!state.isLoading) {
                PlanBottomBar(
                    state = state,
                    onActivate = ::activate,
                    onNotify = {
                        val relative = state.savedOuting?.relativeInformed != true || state.alertChangedSinceInformed
                        openNotify(if (relative) MessageAudience.RELATIVE else MessageAudience.TEAM)
                    },
                    onEnd = {
                        val ended = state.savedOuting
                        viewModel.markBack()
                        if (ended?.relativeInformed == true) share(backMessage(context, state, locale))
                        // The site, where flows are reported, does not know a canyon added in the app.
                        if (state.canyon?.canyon?.id?.let(AppCanyons::isAppCanyon) != true) {
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = resources.getString(R.string.outing_back_report_prompt),
                                    actionLabel = resources.getString(R.string.outing_report_action),
                                )
                                if (result == SnackbarResult.ActionPerformed) state.canyon?.canyon?.id?.let(onReportFlow)
                            }
                        }
                    },
                    onDelay = { minutes ->
                        val informed = state.savedOuting?.relativeInformed == true
                        val newAlert = state.alertAt?.plusMinutes(minutes.toLong())
                        viewModel.delayAlert(minutes)
                        if (informed && newAlert != null) shareNewAlertTime(delayMessage(context, state, newAlert, locale))
                    },
                    onEmergency = { state.canyon?.canyon?.id?.let(onOpenEmergency) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (state.isLoading) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.fillMaxHeight().width(contentWidth).testTag(TestTags.OUTING_PLAN_LIST),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Keyed: the status of a kept outing comes and goes without moving the state of the cards below.
                if (state.savedOuting != null) {
                    item(key = "status") {
                        FollowStatusCard(state = state, timeFormatter = timeFormatter, onNotify = { openNotify(MessageAudience.RELATIVE) })
                    }
                }
                state.linkUpdate?.let { update ->
                    item(key = "link_update") {
                        LinkNoticeCard(
                            title = stringResource(R.string.outing_link_update_title),
                            text = linkUpdateText(resources, update, locale),
                            action = stringResource(R.string.outing_link_update_apply),
                            onAction = viewModel::applyLinkUpdate,
                            onDismiss = viewModel::dismissLinkUpdate,
                            modifier = Modifier.testTag(TestTags.OUTING_LINK_UPDATE),
                        )
                    }
                }
                if (state.ownLinkOutdated) {
                    item(key = "link_outdated") {
                        LinkNoticeCard(
                            title = stringResource(R.string.outing_link_outdated_title),
                            text = null,
                            action = stringResource(R.string.outing_link_outdated_action),
                            onAction = { viewModel.prepareLink(LinkUse.Refresh) },
                            modifier = Modifier.testTag(TestTags.OUTING_LINK_OUTDATED),
                        )
                    }
                }
                item(key = "settings") {
                    PlanSettingsCard(
                        state = state,
                        onCanyonsClick = { overlay = PlanOverlay.CANYONS },
                        onDayClick = { overlay = PlanOverlay.DAY },
                        onDepartureClick = { overlay = PlanOverlay.DEPARTURE },
                        onGroupClick = { overlay = PlanOverlay.GROUP },
                    )
                }
                item(key = "summary") {
                    SummaryCard(state = state, timeFormatter = timeFormatter, onAlertClick = { overlay = PlanOverlay.ALERT_MARGIN })
                }
                state.memo?.let { memo -> item(key = "memo") { MemoCard(memo = memo) } }
                item(key = "detail") {
                    DayDetailCard(
                        state = state,
                        timeFormatter = timeFormatter,
                        expanded = detailExpanded,
                        onToggle = { detailExpanded = !detailExpanded },
                        onAdjust = viewModel::adjustPhase,
                    )
                }
                item(key = "bag") { BagCard(state = state, onClick = { overlay = PlanOverlay.BAG }) }
            }
        }
    }

    val dismiss = { overlay = null }
    when (overlay) {
        PlanOverlay.CANYONS -> CanyonsSheet(
            state = state,
            picker = canyonPicker,
            onDismiss = dismiss,
            onSearch = viewModel::searchCanyons,
            onClosePicker = viewModel::closeCanyonPicker,
            onAdd = viewModel::addCanyon,
            onRemove = viewModel::removeCanyon,
            onLinkSelected = viewModel::selectLink,
            onOpenCanyon = { canyonId ->
                overlay = null
                onOpenCanyon(canyonId)
            },
        )

        PlanOverlay.DAY -> DcDatePickerDialog(
            initialDate = state.choices.date,
            onDateSelected = viewModel::selectDate,
            onDismiss = dismiss,
            minDate = state.today,
        )

        PlanOverlay.DEPARTURE -> DepartureSheet(
            state = state,
            onDismiss = dismiss,
            onPlaceSelected = viewModel::selectPlace,
            onDepartNow = viewModel::departNow,
            onTimeSelected = viewModel::selectAnchorTime,
            onManagePlaces = {
                overlay = null
                onManagePlaces()
            },
            onSetManualDrive = viewModel::setManualDrive,
        )

        PlanOverlay.GROUP -> GroupSheet(
            state = state,
            onDismiss = dismiss,
            onSizeSelected = viewModel::selectGroupSize,
            onLevelSelected = viewModel::selectGroupLevel,
            onShuttleSelected = viewModel::selectShuttle,
        )

        PlanOverlay.ALERT_MARGIN -> AlertMarginDialog(state = state, onMarginSelected = viewModel::selectAlertMargin, onDismiss = dismiss)

        PlanOverlay.NOTIFY -> NotifySheet(
            state = state,
            initialAudience = notifyAudience,
            onDismiss = dismiss,
            onNoteChanged = viewModel::setNote,
            onMeetAtPlaceChanged = viewModel::setMeetAtPlace,
            onSaveSections = viewModel::saveMessageSections,
            onSend = { audience, sections ->
                overlay = null
                if (MessageSection.LINK in sections && appLinks.isConfigured) {
                    viewModel.prepareLink(LinkUse.Message(audience, sections))
                } else {
                    sendMessage(audience, notifyMessage(state, audience, sections, resources, locale, appLinks, null))
                }
            },
        )

        PlanOverlay.SHARE_LINK -> ShareLinkSheet(
            onDismiss = dismiss,
            onSend = { asRoute ->
                overlay = null
                viewModel.prepareLink(LinkUse.Share(asRoute))
            },
            onShowQr = { asRoute ->
                overlay = null
                viewModel.prepareLink(LinkUse.Qr(asRoute))
            },
        )

        PlanOverlay.BAG -> BagDialog(
            state = state,
            onDismiss = dismiss,
            onToggle = viewModel::toggleGear,
            onHide = viewModel::hideGear,
            onRemoveCustom = viewModel::removeCustomGear,
            onAdd = viewModel::addCustomGear,
            onRestore = viewModel::restoreSuggestedGear,
        )

        PlanOverlay.DELETE -> AlertDialog(
            onDismissRequest = dismiss,
            text = { Text(stringResource(R.string.outing_cancel_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    overlay = null
                    viewModel.deleteOuting()
                }) { Text(stringResource(R.string.outing_delete_action)) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        )

        null -> Unit
    }
}

/** "Back from the canyon at 17:10, all is well", for the relative who waits for news. */
private fun backMessage(context: Context, state: OutingPlanUiState, locale: Locale): String {
    val strings = ResourceOutingMessageStrings(context.resources)
    // In the canyon's hours, like every time of the plan the relative received.
    val now = LocalDateTime.now(state.zone)
    return strings.back(state.title.orEmpty(), timeOfOuting(now, now.toLocalDate(), locale))
}

/** The new alert time, for the relative who waits for news. */
private fun delayMessage(context: Context, state: OutingPlanUiState, alertAt: LocalDateTime, locale: Locale): String {
    val strings = ResourceOutingMessageStrings(context.resources)
    return strings.delay(
        state.title.orEmpty(),
        timeOfOuting(alertAt, state.choices.date, locale),
        state.emergencyNumbers.first().number,
    )
}

/** An event of the whole day in the calendar app, with the message for the team as its description. */
private fun addToCalendar(context: Context, state: OutingPlanUiState, locale: Locale, appLinks: AppLinks) {
    val title = state.title ?: return
    val schedule = state.schedule ?: return
    val begin = schedule.leavePlace ?: schedule.arriveParking
    val end = schedule.backAtPlace?.estimate ?: schedule.readyToLeave?.estimate ?: state.expectedBack ?: return
    // The times of the plan are the canyon's: the event lands at the right moment wherever the phone is.
    val zone = state.zone
    val resources = context.resources
    val description = outingMessageData(state, resources, locale, appLinks)?.let { data ->
        buildOutingMessage(
            ResourceOutingMessageStrings(resources),
            data,
            MessageAudience.TEAM,
            MessageAudience.TEAM.defaultSections,
        )
    }
    val intent = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin.atZone(zone).toInstant().toEpochMilli())
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end.atZone(zone).toInstant().toEpochMilli())
        .putExtra(CalendarContract.Events.TITLE, resources.getString(R.string.outing_calendar_title, title))
        .putExtra(CalendarContract.Events.DESCRIPTION, description)
    state.meetingParking?.let { point ->
        intent.putExtra(CalendarContract.Events.EVENT_LOCATION, String.format(Locale.ROOT, "%.5f, %.5f", point.latitude, point.longitude))
    }
    context.startActivitySafely(intent)
}

/** "Riolan + Aiglun, samedi 4 juillet : <link>", or "Itinéraire Riolan + Aiglun : <link>". */
private fun linkShareText(
    resources: android.content.res.Resources,
    state: OutingPlanUiState,
    link: String,
    asRoute: Boolean,
    locale: Locale,
): String {
    val title = state.title.orEmpty()
    if (asRoute) return resources.getString(R.string.outing_link_share_route, title, link)
    val day = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(state.choices.date)
    return resources.getString(R.string.outing_link_share_dated, title, day, link)
}

/** "Rendez-vous 08:30, samedi 4 juillet": what the new version of a shared outing says. */
private fun linkUpdateText(resources: android.content.res.Resources, update: LinkUpdate, locale: Locale): String {
    val time = update.outing.summary.meet ?: update.outing.anchorTime
    val formattedTime = java.time.format.DateTimeFormatter.ofLocalizedTime(
        java.time.format.FormatStyle.SHORT,
    ).withLocale(locale).format(time)
    val day = update.outing.date?.let { java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(it) }.orEmpty()
    return resources.getString(R.string.outing_link_update_body, formattedTime, day)
}

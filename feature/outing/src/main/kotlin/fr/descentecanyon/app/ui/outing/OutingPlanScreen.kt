package fr.descentecanyon.app.ui.outing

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.ui.common.LocalAppLinks
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.rememberNow
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The plan of an outing, at a glance: the times, the conditions and the alert in tiles, each opening its
 * details; on site, the return and the decision to take first. One action at the bottom follows the
 * outing from its confirmation to the return. A new [decisionRequest] (from the notification of the
 * outing under way) opens the decision sheet.
 */
@Composable
fun OutingPlanScreen(
    onBackClick: () -> Unit,
    onOpenEmergency: (Int) -> Unit,
    onReportFlow: (Int, LocalDate) -> Unit,
    onOpenCanyon: (canyonId: Int) -> Unit,
    onManagePlaces: () -> Unit,
    onOpenOutingSettings: () -> Unit,
    onOutingDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    decisionRequest: Long = 0,
    viewModel: OutingPlanViewModel = hiltViewModel(),
) {
    val plan by viewModel.uiState.collectAsStateWithLifecycle()
    val now = rememberNow(plan.zone)
    // Prepared the day before and opened again on the day: "tomorrow" has become today.
    val state = plan.copy(today = now.toLocalDate())
    val canyonPicker by viewModel.canyonPicker.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    val timeFormatter = rememberTimeFormatter()
    val contentWidth = rememberDcContentWidth(maxWidth = 720.dp)
    var overlay by rememberSaveable { mutableStateOf<PlanOverlay?>(null) }
    var notifyAudience by rememberSaveable { mutableStateOf(MessageAudience.RELATIVE) }
    var doubts by rememberSaveable { mutableStateOf(emptySet<DecisionDoubt>()) }
    val moment = state.momentAt(now)
    var answeredRequest by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(decisionRequest, state.isLoading) {
        // Once the outing is read: the sheet opens on the moment it is at.
        if (decisionRequest != answeredRequest && !state.isLoading) {
            answeredRequest = decisionRequest
            overlay = PlanOverlay.DECISION
        }
    }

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
    val haptics = LocalHapticFeedback.current
    val activate = rememberPlanActivation(
        state = state,
        confirmTracking = ::confirmTracking,
        onConfirm = {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            viewModel.confirm()
        },
        onAddedToStayShown = viewModel::addedToStayShown,
        onAddedFromLinkShown = viewModel::addedFromLinkShown,
    )
    val sharing = rememberPlanSharing(state = state, onRelativeInformed = viewModel::markRelativeInformed)
    PlanPreparedLink(state = state, sharing = sharing, snackbarHostState = snackbarHostState, onHandled = viewModel::linkHandled)

    // A deleted outing has nothing left to show: back to the list of the outings.
    LaunchedEffect(state.deleted) {
        if (state.deleted) onOutingDeleted()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            PlanTopBar(
                state = state,
                onBackClick = onBackClick,
                onOpenCanyon = onOpenCanyon,
                onOpenOverlay = { overlay = it },
                onNotify = ::openNotify,
                onOpenOutingSettings = onOpenOutingSettings,
            )
        },
        bottomBar = {
            if (!state.isLoading) {
                PlanActionBar(
                    state = state,
                    viewModel = viewModel,
                    sharing = sharing,
                    snackbarHostState = snackbarHostState,
                    scope = scope,
                    onActivate = activate,
                    onNotify = ::openNotify,
                    onOpenEmergency = onOpenEmergency,
                    onReportFlow = onReportFlow,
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
            PlanList(
                state = state,
                viewModel = viewModel,
                moment = moment,
                doubts = doubts.count { it.moment == moment },
                timeFormatter = timeFormatter,
                onOpenOverlay = { overlay = it },
                onNotify = ::openNotify,
                modifier = Modifier.fillMaxHeight().width(contentWidth),
            )
        }
    }

    PlanOverlays(
        overlay = overlay,
        state = state,
        canyonPicker = canyonPicker,
        notifyAudience = notifyAudience,
        viewModel = viewModel,
        sharing = sharing,
        onDismiss = { overlay = null },
        onOpenCanyon = onOpenCanyon,
        onManagePlaces = onManagePlaces,
        moment = moment,
        now = now,
        doubts = doubts,
        onToggleDoubt = { doubt -> doubts = if (doubt in doubts) doubts - doubt else doubts + doubt },
        onOpenOverlay = { overlay = it },
        // Nothing is kept of an outing not confirmed: leaving it is enough.
        onGiveUp = { if (state.savedOuting != null) overlay = PlanOverlay.DELETE else onBackClick() },
        onOpenEmergency = { state.canyon?.canyon?.id?.let(onOpenEmergency) },
    )
}

/** The title of the outing, the way to the sheet of its canyon and the other actions in a menu. */
@Composable
private fun PlanTopBar(
    state: OutingPlanUiState,
    onBackClick: () -> Unit,
    onOpenCanyon: (canyonId: Int) -> Unit,
    onOpenOverlay: (PlanOverlay) -> Unit,
    onNotify: (MessageAudience) -> Unit,
    onOpenOutingSettings: () -> Unit,
) {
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
                    onClick = { if (state.nextCanyons.isEmpty()) onOpenCanyon(canyonId) else onOpenOverlay(PlanOverlay.CANYONS) },
                    modifier = Modifier.testTag(TestTags.OUTING_OPEN_SHEET),
                ) {
                    Icon(Icons.Default.Description, contentDescription = stringResource(R.string.outing_open_sheet))
                }
            }
            PlanMenu(state = state, onOpenOverlay = onOpenOverlay, onNotify = onNotify, onOpenOutingSettings = onOpenOutingSettings)
        },
    )
}

@Composable
private fun PlanMenu(
    state: OutingPlanUiState,
    onOpenOverlay: (PlanOverlay) -> Unit,
    onNotify: (MessageAudience) -> Unit,
    onOpenOutingSettings: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val appLinks = LocalAppLinks.current
    var menu by remember { mutableStateOf(false) }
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
                    onNotify(if (state.savedOuting?.relativeInformed == true) MessageAudience.TEAM else MessageAudience.RELATIVE)
                },
            )
            if (appLinks.isConfigured) {
                DcDropdownMenuItem(
                    text = stringResource(R.string.outing_link_share_action),
                    icon = Icons.Default.Link,
                    onClick = {
                        menu = false
                        onOpenOverlay(PlanOverlay.SHARE_LINK)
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
                        onOpenOverlay(PlanOverlay.DELETE)
                    },
                )
            }
        }
    }
}

/** The one action at the bottom, with what ending or delaying the outing sends to the relative. */
@Composable
private fun PlanActionBar(
    state: OutingPlanUiState,
    viewModel: OutingPlanViewModel,
    sharing: PlanSharing,
    snackbarHostState: SnackbarHostState,
    scope: CoroutineScope,
    onActivate: () -> Unit,
    onNotify: (MessageAudience) -> Unit,
    onOpenEmergency: (Int) -> Unit,
    onReportFlow: (Int, LocalDate) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    // Read once the snackbar is answered, long after the outing ended.
    val latestState by rememberUpdatedState(state)
    PlanBottomBar(
        state = state,
        onActivate = onActivate,
        onNotify = {
            val relative = state.savedOuting?.relativeInformed != true || state.alertChangedSinceInformed
            onNotify(if (relative) MessageAudience.RELATIVE else MessageAudience.TEAM)
        },
        onEnd = {
            val ended = state.savedOuting
            viewModel.markBack()
            if (ended?.relativeInformed == true) sharing.share(backMessage(context, state, locale))
            // The site, where flows are reported, does not know a canyon added in the app.
            if (state.canyon?.canyon?.id?.let(AppCanyons::isAppCanyon) != true) {
                scope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = resources.getString(R.string.outing_back_report_prompt),
                        actionLabel = resources.getString(R.string.outing_report_action),
                    )
                    if (result ==
                        SnackbarResult.ActionPerformed
                    ) {
                        latestState.canyon?.canyon?.id?.let { onReportFlow(it, latestState.choices.date) }
                    }
                }
            }
        },
        onDelay = { minutes ->
            val informed = state.savedOuting?.relativeInformed == true
            val newAlert = state.alertAt?.plusMinutes(minutes.toLong())
            viewModel.delayAlert(minutes)
            if (informed && newAlert != null) sharing.shareNewAlertTime(delayMessage(context, state, newAlert, locale))
        },
        onEmergency = { state.canyon?.canyon?.id?.let(onOpenEmergency) },
    )
}

/** The cards of the plan, in the order they are read. */
@Composable
private fun PlanList(
    state: OutingPlanUiState,
    viewModel: OutingPlanViewModel,
    moment: OutingMoment,
    doubts: Int,
    timeFormatter: DateTimeFormatter,
    onOpenOverlay: (PlanOverlay) -> Unit,
    onNotify: (MessageAudience) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    LazyColumn(
        modifier = modifier.testTag(TestTags.OUTING_PLAN_LIST),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Keyed: a notice comes and goes without moving the state of the cards below.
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
        item(key = "overview") {
            PlanOverview(
                state = state,
                moment = moment,
                doubts = doubts,
                timeFormatter = timeFormatter,
                onOpen = onOpenOverlay,
                onNotify = { onNotify(MessageAudience.RELATIVE) },
            )
        }
        state.memo?.let { memo -> item(key = "memo") { MemoCard(memo = memo) } }
    }
}

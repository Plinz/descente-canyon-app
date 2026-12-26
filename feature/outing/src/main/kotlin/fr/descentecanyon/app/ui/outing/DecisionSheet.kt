package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.VigilanceStatus
import fr.descentecanyon.app.domain.usecase.EasierCanyon
import fr.descentecanyon.app.domain.usecase.GetEasierCanyonsUseCase
import fr.descentecanyon.app.ui.components.EstimateThenReport
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.components.relativeDayPhrase
import fr.descentecanyon.app.ui.components.shortRelativeDayLabel
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcFlowBadge
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Go or give up", "go on or get out": what the app knows, with its date, then what only the group can
 * judge. Only what raises a doubt is touched; each doubt says what to do and where that comes from.
 * With no doubt touched the sheet concludes nothing: it never says the canyon is safe.
 */
@Composable
internal fun DecisionSheet(
    state: OutingPlanUiState,
    initialMoment: OutingMoment,
    doubts: Set<DecisionDoubt>,
    onToggle: (DecisionDoubt) -> Unit,
    onOpenCanyon: (Int) -> Unit,
    onGiveUp: () -> Unit,
    onEmergency: () -> Unit,
    onDismiss: () -> Unit,
) {
    var moment by rememberSaveable { mutableStateOf(initialMoment) }
    val shown = DecisionDoubt.entries.filter { it.moment == moment }
    val touched = shown.filter { it in doubts }
    val easier: @Composable () -> Unit = {
        if (touched.any { it.suggestsEasier }) EasierCanyons(state, onOpenCanyon)
    }
    OutingSheet(title = stringResource(moment.decisionTitle), onDismiss = onDismiss, modifier = Modifier.testTag(TestTags.DECISION_SHEET)) {
        MomentTabs(moment, onSelected = { moment = it })
        if (moment != OutingMoment.DESCENT) KnownFacts(state)
        Text(
            stringResource(if (moment == OutingMoment.DESCENT) R.string.decision_prompt_descent else R.string.decision_prompt),
            style = MaterialTheme.typography.bodyLarge,
        )
        shown.forEach { doubt ->
            DoubtTile(doubt = doubt, fact = doubtFact(doubt, state), touched = doubt in doubts, onToggle = { onToggle(doubt) })
        }
        // In the canyon, where to get out is what each doubt asks next.
        if (moment == OutingMoment.DESCENT && touched.isNotEmpty()) {
            sheetEscapes(state)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        if (moment == OutingMoment.PREPARATION) easier()
        when {
            moment == OutingMoment.DESCENT -> EmergencyButton(onEmergency)
            touched.isNotEmpty() -> GiveUpButton(onGiveUp)
        }
        // On site, giving up comes before going elsewhere.
        if (moment == OutingMoment.ARRIVAL) easier()
        Text(stringResource(R.string.decision_footer), style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textMuted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MomentTabs(selected: OutingMoment, onSelected: (OutingMoment) -> Unit) {
    val colors = LocalDcColors.current
    val moments = OutingMoment.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        moments.forEachIndexed { index, moment ->
            SegmentedButton(
                selected = moment == selected,
                onClick = { onSelected(moment) },
                shape = SegmentedButtonDefaults.itemShape(index, moments.size),
                icon = {},
                // No colour of approval on the way to a decision.
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.textPrimary,
                    activeContentColor = colors.backgroundElevated,
                ),
                modifier = Modifier.heightIn(min = 52.dp).testTag(TestTags.decisionMoment(moment.name)),
            ) {
                Text(
                    stringResource(
                        when (moment) {
                            OutingMoment.PREPARATION -> R.string.decision_tab_before
                            OutingMoment.ARRIVAL -> R.string.decision_tab_on_site
                            OutingMoment.DESCENT -> R.string.outing_step_descent
                        },
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

/** What the app knows of the day, each fact with its date: shown, never asked. */
@Composable
private fun KnownFacts(state: OutingPlanUiState) {
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val colors = LocalDcColors.current
    val timeFormatter = rememberTimeFormatter()
    Surface(shape = LocalDcShapes.current.lg, color = colors.surfaceRaised, border = BorderStroke(1.dp, colors.borderSubtle)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.vigilance?.takeIf { it.status is VigilanceStatus.Warned }?.let { VigilanceSignal(it) }
            FlowSignal(state)
            state.dayWeather?.let { day ->
                Fact(
                    weatherIcon(day.condition),
                    forecastText(resources, day, locale),
                    state.forecastAt?.let { stringResource(R.string.outing_forecast_at, dateTimeText(it, state)) },
                )
            }
                ?: Fact(
                    Icons.Default.WarningAmber,
                    stringResource(if (state.isWeatherLoading) R.string.loading else R.string.outing_conditions_no_forecast),
                    null,
                    colors.warning,
                )
            when (val daylight = state.daylight) {
                is DaylightCheck.Ok -> daylight.latestDescentStart?.let {
                    Fact(Icons.Default.WbTwilight, stringResource(R.string.outing_daylight_turn_around, it.format(timeFormatter)), null)
                }

                is DaylightCheck.Late -> Fact(
                    Icons.Default.WbTwilight,
                    daylightLateText(state, daylight, timeFormatter),
                    null,
                    MaterialTheme.colorScheme.error,
                )

                DaylightCheck.Unknown -> Fact(Icons.Default.WbTwilight, stringResource(R.string.outing_daylight_unknown), null)
            }
        }
    }
}

/** The flow estimated, with the time of the estimate, then the last one reported, with its day. */
@Composable
internal fun FlowSignal(state: OutingPlanUiState) {
    val report = state.lastReport?.let {
        stringResource(R.string.outing_conditions_last_report, debitLevelLabel(it.niveau), relativeDayPhrase(it.date, state.today))
    }
    val estimate = flowEstimateLabel(state)
    if (estimate != null) {
        Fact(
            Icons.Default.WaterDrop,
            stringResource(R.string.outing_conditions_estimate, estimate),
            state.estimateAt?.let { stringResource(R.string.outing_estimate_at, dateTimeText(it, state)) },
            more = report,
        )
    } else {
        Fact(
            Icons.Default.WaterDrop,
            report ?: stringResource(
                R.string.outing_conditions_estimate,
                stringResource(R.string.outing_flow_unknown).replaceFirstChar { it.lowercase() },
            ),
            null,
        )
    }
}

/** Something the app knows: in a line, with when it was known, and [more] on the same subject. */
@Composable
internal fun Fact(
    icon: ImageVector,
    text: String,
    dated: String?,
    tint: Color = LocalDcColors.current.textSecondary,
    more: String? = null,
) {
    val colors = LocalDcColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Column {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            dated?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textMuted) }
            more?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary) }
        }
    }
}

/** "26/12/2026 14:32", in the hours of the canyon. */
@Composable
internal fun dateTimeText(instant: Instant, state: OutingPlanUiState): String = DateTimeFormatter.ofLocalizedDateTime(
    FormatStyle.SHORT,
).withLocale(LocalLocale.current.platformLocale).format(instant.atZone(state.zone))

/** What the plan already says of [doubt], to judge it on. */
@Composable
private fun doubtFact(doubt: DecisionDoubt, state: OutingPlanUiState): String? {
    val timeFormatter = rememberTimeFormatter()
    return when (doubt) {
        DecisionDoubt.LEVEL -> listOfNotNull(
            state.canyon?.canyon?.cotation?.takeIf { it.isNotBlank() },
            state.schedule?.longestOnFoot?.let { stringResource(R.string.decision_level_fact, formatDuration(it)) },
            pluralStringResource(R.plurals.outing_group_size, state.choices.groupSize, state.choices.groupSize),
        ).joinToString(" · ")

        DecisionDoubt.ESCAPES -> sheetEscapes(state) ?: stringResource(R.string.decision_exits_unknown)

        DecisionDoubt.HARD_TO_GIVE_UP -> stringResource(R.string.decision_give_up_hard_fact)

        DecisionDoubt.HIGH_WATER -> flowEstimateLabel(state)?.let { stringResource(R.string.outing_conditions_estimate, it) }

        DecisionDoubt.PEOPLE -> stringResource(R.string.decision_people_fact)

        DecisionDoubt.LATE -> {
            val end = state.schedule?.lastDescentEnd?.estimate
            val sunset = state.sunset
            if (end == null || sunset == null) {
                null
            } else {
                stringResource(R.string.decision_late_fact, end.format(timeFormatter), sunset.format(timeFormatter))
            }
        }

        DecisionDoubt.OTHER_WEATHER, DecisionDoubt.RISING_WATER, DecisionDoubt.WORSE_WEATHER, DecisionDoubt.COLD_OR_TIRED -> null
    }
}

/** What the sheet says of the engagement and the escape routes. */
@Composable
private fun sheetEscapes(state: OutingPlanUiState): String? = state.canyon?.engagement?.replace(WHITESPACE, " ")?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?.let { stringResource(R.string.decision_exits_sheet, it) }

/** One doubt, large enough for wet hands: touched it stays marked and says what to do, touched again it goes. */
@Composable
private fun DoubtTile(doubt: DecisionDoubt, fact: String?, touched: Boolean, onToggle: () -> Unit) {
    val colors = LocalDcColors.current
    val shape = LocalDcShapes.current.lg
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .toggleable(value = touched, role = Role.Checkbox, onValueChange = { onToggle() })
            .testTag(TestTags.decisionDoubt(doubt.name)),
        shape = shape,
        color = if (touched) colors.warning.copy(alpha = 0.18f) else colors.surfaceBase,
        border = BorderStroke(if (touched) 2.dp else 1.dp, if (touched) colors.warning else colors.borderStrong),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                if (touched) Icons.Default.WarningAmber else doubt.icon,
                contentDescription = null,
                tint = if (touched) colors.warning else colors.textSecondary,
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(doubt.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                fact?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = if (touched) FACT_LINES_TOUCHED else FACT_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (touched) {
                    Text(stringResource(doubt.advice), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.decision_source, doubt.sources),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun GiveUpButton(onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            onClick = onClick,
            border = BorderStroke(2.dp, LocalDcColors.current.borderStrong),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(TestTags.DECISION_GIVE_UP),
        ) {
            Text(stringResource(R.string.decision_give_up), style = MaterialTheme.typography.titleMedium)
        }
        Text(
            stringResource(R.string.decision_give_up_hint),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
        )
    }
}

@Composable
private fun EmergencyButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
    ) {
        Icon(Icons.Default.Sos, contentDescription = null)
        Text(
            stringResource(R.string.emergency_open),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** The canyons to fall back on: less difficult, close, with a flow estimated correct at most. */
@Composable
private fun EasierCanyons(state: OutingPlanUiState, onOpenCanyon: (Int) -> Unit, viewModel: EasierCanyonsViewModel = hiltViewModel()) {
    val canyonId = state.canyon?.canyon?.id
    LaunchedEffect(canyonId, state.choices.date) { canyonId?.let { viewModel.load(it, state.choices.date) } }
    val canyons = viewModel.canyons.collectAsStateWithLifecycle().value ?: return
    val colors = LocalDcColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag(TestTags.DECISION_EASIER)) {
        Text(
            stringResource(R.string.decision_easier_title, GetEasierCanyonsUseCase.RADIUS_KM),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (canyons.isEmpty()) {
            Text(stringResource(R.string.decision_easier_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            canyons.forEach { EasierCanyonCard(it, onClick = { onOpenCanyon(it.canyon.summary.id) }) }
            Text(stringResource(R.string.decision_easier_note), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
    }
}

@Composable
private fun EasierCanyonCard(easier: EasierCanyon, onClick: () -> Unit) {
    val colors = LocalDcColors.current
    val summary = easier.canyon.summary
    DcCard(onClick = onClick, modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    summary.nom,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${summary.cotation} · ${formatKm(easier.canyon.distanceKm)} km",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                EstimateThenReport(easier.estimate) { withDay ->
                    easier.report?.let { report ->
                        DcFlowBadge(niveau = report.niveau, label = debitLevelShortLabel(report.niveau))
                        if (withDay) {
                            Text(
                                shortRelativeDayLabel(report.date),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textMuted,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
            Chevron()
        }
    }
}

private val WHITESPACE = Regex("\\s+")
private const val FACT_LINES = 2
private const val FACT_LINES_TOUCHED = 6

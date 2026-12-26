package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.OutingPhase
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.TimeWindow
import fr.descentecanyon.app.domain.model.VigilanceStatus
import fr.descentecanyon.app.domain.model.WeatherCondition
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.components.debitRangeLabel
import fr.descentecanyon.app.ui.components.reportedDayPhrase
import fr.descentecanyon.app.ui.components.seasonPeriodsText
import fr.descentecanyon.app.ui.components.vigilanceHours
import fr.descentecanyon.app.ui.components.vigilanceLabel
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.LocalDcTypography
import fr.descentecanyon.app.ui.design.dcFlowTextColor
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What the plan says at a glance: the times large, then the flow, the weather, the sunset and the
 * alert, a value and a few words each. Everything touched opens its details in a sheet, as its
 * chevron says. Once on site, the return and the decision to take come first.
 */
@Composable
internal fun PlanOverview(
    state: OutingPlanUiState,
    moment: OutingMoment,
    doubts: Int,
    timeFormatter: DateTimeFormatter,
    onOpen: (PlanOverlay) -> Unit,
    onNotify: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (moment == OutingMoment.PREPARATION) {
            ChoicePills(state, onOpen)
            TimesTile(state, timeFormatter, onClick = { onOpen(PlanOverlay.TIMES) })
        } else {
            BackTile(state, timeFormatter, onClick = { onOpen(PlanOverlay.TIMES) })
            DecisionTile(moment, doubts, onClick = { onOpen(PlanOverlay.DECISION) })
        }
        PlanWarnings(state, onConditions = { onOpen(PlanOverlay.CONDITIONS) }, onNotify = onNotify)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TileRow {
                FlowTile(state, onClick = { onOpen(PlanOverlay.CONDITIONS) })
                WeatherTile(state, onClick = { onOpen(PlanOverlay.CONDITIONS) })
            }
            TileRow {
                SunsetTile(state, moment, timeFormatter, onClick = { onOpen(PlanOverlay.TIMES) })
                AlertTile(state, timeFormatter, onClick = { onOpen(PlanOverlay.ALERT_MARGIN) })
            }
        }
        DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 0.dp) {
            if (moment == OutingMoment.PREPARATION) {
                PlanLine(
                    icon = Icons.AutoMirrored.Filled.AltRoute,
                    label = stringResource(moment.decisionTitle),
                    value = doubtsLabel(doubts),
                    valueColor = LocalDcColors.current.warning,
                    onClick = { onOpen(PlanOverlay.DECISION) },
                    modifier = Modifier.testTag(TestTags.OUTING_DECISION),
                )
            } else {
                // The choices leave the top of the screen, not the plan.
                val chained = state.nextCanyons.isNotEmpty()
                if (chained || moment == OutingMoment.ARRIVAL) {
                    PlanLine(
                        icon = Icons.Default.Landscape,
                        label = stringResource(if (chained) R.string.outing_canyons_label else R.string.outing_canyons_add_hint),
                        value = (state.nextCanyons.size + 1).toString().takeIf { chained },
                        onClick = { onOpen(PlanOverlay.CANYONS) },
                    )
                    LineDivider()
                }
                PlanLine(
                    icon = Icons.Default.Groups,
                    label = stringResource(R.string.outing_group_title),
                    value = peopleLabel(state),
                    onClick = { onOpen(PlanOverlay.GROUP) },
                )
            }
            LineDivider()
            val (packed, total) = state.bagProgress()
            PlanLine(
                icon = Icons.Default.Backpack,
                label = stringResource(R.string.outing_bag_title),
                value = "$packed / $total",
                note = stringResource(R.string.gear_headlamps_advice).takeIf { needsHeadlamps(state.daylight) },
                onClick = { onOpen(PlanOverlay.BAG) },
                modifier = Modifier.testTag(TestTags.OUTING_BAG),
            )
        }
    }
}

/** The choices of the plan, short: the day, the group and the canyons; the departure is with the times. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoicePills(state: OutingPlanUiState, onOpen: (PlanOverlay) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoicePill(
            Icons.Default.CalendarMonth,
            shortDayLabel(state.choices.date, state.today),
            onClick = { onOpen(PlanOverlay.DAY) },
            modifier = Modifier.testTag(TestTags.OUTING_DAY_ROW),
        )
        ChoicePill(
            Icons.Default.Groups,
            peopleLabel(state),
            onClick = { onOpen(PlanOverlay.GROUP) },
            modifier = Modifier.testTag(TestTags.OUTING_GROUP_ROW),
        )
        val chained = state.nextCanyons.size
        ChoicePill(
            if (chained == 0) Icons.Default.Add else Icons.Default.Landscape,
            if (chained == 0) {
                stringResource(R.string.outing_pill_canyon)
            } else {
                pluralStringResource(R.plurals.outing_canyon_count, chained + 1, chained + 1)
            },
            description = stringResource(R.string.outing_canyons_add_hint).takeIf { chained == 0 },
            onClick = { onOpen(PlanOverlay.CANYONS) },
            modifier = Modifier.testTag(TestTags.OUTING_CANYONS_ROW),
        )
    }
}

@Composable
private fun ChoicePill(icon: ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier, description: String? = null) {
    val colors = LocalDcColors.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = LocalDcShapes.current.pill,
        color = colors.surfaceBase,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
        }
    }
}

@Composable
private fun peopleLabel(state: OutingPlanUiState): String =
    pluralStringResource(R.plurals.outing_people_short, state.choices.groupSize, state.choices.groupSize)

/** "Demain 27 déc.", "sam. 2 janv.": the day in a pill. */
@Composable
private fun shortDayLabel(date: LocalDate, today: LocalDate): String {
    val locale = LocalLocale.current.platformLocale
    val short = shortDate(date, locale)
    return when (date) {
        today -> stringResource(R.string.outing_day_today)
        today.plusDays(1) -> "${stringResource(R.string.outing_day_tomorrow)} $short"
        else -> "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} $short".replaceFirstChar { it.titlecase(locale) }
    }
}

/** "27 déc.", "Dec 27", "27. Dez.": the day and month in the order of the language. */
internal fun shortDate(date: LocalDate, locale: Locale): String {
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMM")
    return DateTimeFormatter.ofPattern(pattern, locale).format(date)
}

/** The day in three times: leaving, starting the descent, back. */
@Composable
private fun TimesTile(state: OutingPlanUiState, timeFormatter: DateTimeFormatter, onClick: () -> Unit) {
    val schedule = state.schedule ?: return
    val colors = LocalDcColors.current
    DcCard(modifier = Modifier.fillMaxWidth().testTag(TestTags.OUTING_SUMMARY), onClick = onClick, contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TileLabel(stringResource(R.string.outing_times_title))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val leave = schedule.leavePlace
                BigTime(
                    stringResource(if (leave != null) R.string.outing_departure_label else R.string.outing_times_parking),
                    leave ?: schedule.arriveParking,
                    timeFormatter,
                )
                BigTime(stringResource(R.string.outing_step_descent), schedule.descentStart?.estimate, timeFormatter)
                BigTime(stringResource(R.string.outing_step_return), schedule.backAtCar?.estimate, timeFormatter)
            }
            // The other canyons of the day, each at its time.
            val names = canyonNames(state)
            schedule.nextCanyons.forEachIndexed { index, next ->
                val time = next.descentStart?.estimate?.format(timeFormatter) ?: NO_TIME
                TileNote("$time  ${descentStartLabel(names[index + 1], chained = true)}")
            }
            TileNote(backWindowText(schedule.backAtCar, timeFormatter), color = colors.textSecondary)
        }
    }
}

@Composable
private fun backWindowText(back: TimeWindow?, timeFormatter: DateTimeFormatter): String = if (back == null) {
    stringResource(R.string.outing_times_unknown)
} else {
    stringResource(R.string.outing_times_back, back.earliest.format(timeFormatter), back.latest.format(timeFormatter))
}

@Composable
private fun RowScope.BigTime(label: String, time: LocalDateTime?, timeFormatter: DateTimeFormatter) {
    val colors = LocalDcColors.current
    Column(modifier = Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        Text(
            time?.format(timeFormatter) ?: NO_TIME,
            // "10:30 PM" in a third of a narrow screen: smaller rather than cut.
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 26.sp),
            maxLines = 1,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
        )
    }
}

/** The times in full: the day and the departure to change, then the thread of the day. */
@Composable
internal fun TimesSheet(
    state: OutingPlanUiState,
    now: LocalDateTime?,
    onOpen: (PlanOverlay) -> Unit,
    onAdjust: (canyon: Int, OutingPhase, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val timeFormatter = rememberTimeFormatter()
    val fromPlace = state.place?.takeIf { (state.schedule?.anchor ?: state.choices.anchor) == OutingAnchor.LEAVE_PLACE }
    OutingSheet(title = stringResource(R.string.outing_times_title), onDismiss = onDismiss) {
        DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 0.dp) {
            PlanLine(
                icon = Icons.Default.CalendarMonth,
                label = stringResource(R.string.outing_date_label),
                value = shortDayLabel(state.choices.date, state.today),
                onClick = { onOpen(PlanOverlay.DAY) },
            )
            LineDivider()
            PlanLine(
                icon = Icons.Default.DirectionsCar,
                label = if (fromPlace != null) {
                    stringResource(R.string.outing_step_leave_place, fromPlace.name)
                } else {
                    stringResource(R.string.outing_step_arrive_parking)
                },
                value = state.choices.anchorTime.format(timeFormatter),
                onClick = { onOpen(PlanOverlay.DEPARTURE) },
                modifier = Modifier.testTag(TestTags.OUTING_DEPARTURE_ROW),
            )
        }
        DayThread(state = state, now = now, timeFormatter = timeFormatter, onAdjust = onAdjust)
    }
}

/** On site, the time that counts: the return expected, and at the latest. */
@Composable
private fun BackTile(state: OutingPlanUiState, timeFormatter: DateTimeFormatter, onClick: () -> Unit) {
    val colors = LocalDcColors.current
    DcCard(
        modifier = Modifier.fillMaxWidth().testTag(TestTags.OUTING_SUMMARY),
        variant = DcCardVariant.Condition,
        onClick = onClick,
        contentPadding = 14.dp,
    ) {
        Column {
            TileLabel(stringResource(R.string.outing_back_label))
            Text(
                state.schedule?.backAtCar?.estimate?.format(timeFormatter) ?: NO_TIME,
                fontSize = 40.sp,
                lineHeight = 46.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
            val latest = state.schedule?.backAtCar?.latest
            Text(
                if (latest != null) {
                    stringResource(R.string.outing_back_latest, latest.format(timeFormatter))
                } else {
                    stringResource(R.string.outing_times_unknown)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textSecondary,
            )
        }
    }
}

/** On site, the question to settle together, large enough for wet hands. */
@Composable
private fun DecisionTile(moment: OutingMoment, doubts: Int, onClick: () -> Unit) {
    val colors = LocalDcColors.current
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag(TestTags.OUTING_DECISION),
        shape = LocalDcShapes.current.lg,
        color = colors.surfaceBase,
        border = BorderStroke(2.dp, colors.borderStrong),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 80.dp).padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.AltRoute,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(moment.decisionTitle),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                val pending = doubtsLabel(doubts)
                Text(
                    pending
                        ?: stringResource(
                            if (moment == OutingMoment.DESCENT) R.string.decision_continue_hint else R.string.decision_go_hint,
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (pending != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (pending != null) colors.warning else colors.textSecondary,
                )
            }
            Chevron()
        }
    }
}

@Composable
private fun doubtsLabel(doubts: Int): String? = if (doubts == 0) null else pluralStringResource(R.plurals.decision_doubts, doubts, doubts)

/** One warning of the plan, in a few words; its sentence is in the sheet of the conditions. */
private data class PlanWarning(val text: String, val severe: Boolean)

/** What calls for a second look, and nothing when nothing does; then a relative who holds an older alert time. */
@Composable
private fun PlanWarnings(state: OutingPlanUiState, onConditions: () -> Unit, onNotify: () -> Unit) {
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val warnings = buildList {
        state.vigilance?.let { vigilance ->
            (vigilance.status as? VigilanceStatus.Warned)?.let { warned ->
                val hours = vigilanceHours(resources, warned.worst, vigilance.readAt)
                add(PlanWarning("${vigilanceLabel(resources, warned.worst)}, $hours", severe = true))
            }
        }
        if (state.dayWeather?.condition == WeatherCondition.THUNDERSTORM) {
            add(PlanWarning(stringResource(R.string.outing_warning_storm), severe = true))
        }
        if (state.daylight is DaylightCheck.Late) {
            add(PlanWarning(stringResource(R.string.outing_sunset_late).replaceFirstChar { it.titlecase(locale) }, severe = true))
        }
        (state.season as? SeasonCheck.OffSeason)?.let {
            add(PlanWarning(stringResource(R.string.outing_warning_off_season, seasonPeriodsText(it.season)), severe = false))
        }
    }
    if (warnings.isNotEmpty()) {
        WarningBand(
            severe = warnings.any { it.severe },
            onClick = onConditions,
            modifier = Modifier.testTag(TestTags.OUTING_WARNINGS),
        ) {
            warnings.forEach { WarningText(it.text) }
        }
    }
    val informedAt = state.savedOuting?.informedAlertAt
    val alertAt = state.alertAt
    if (state.alertChangedSinceInformed && informedAt != null && alertAt != null) {
        WarningBand(severe = false, onClick = onNotify, modifier = Modifier.testTag(TestTags.OUTING_ALERT_CHANGED)) {
            val told = timeOfOuting(LocalDateTime.ofInstant(informedAt, state.zone), state.choices.date, locale)
            WarningText(stringResource(R.string.outing_status_alert_changed, told, timeOfOuting(alertAt, state.choices.date, locale)))
            Text(
                stringResource(R.string.outing_alert_changed_action),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun WarningBand(severe: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val tint = if (severe) MaterialTheme.colorScheme.error else LocalDcColors.current.warning
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = LocalDcShapes.current.lg,
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
            Chevron()
        }
    }
}

@Composable
private fun WarningText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = LocalDcColors.current.textPrimary)
}

/** The estimate of the day with the last report below; without an estimate, the last report alone. */
@Composable
private fun RowScope.FlowTile(state: OutingPlanUiState, onClick: () -> Unit) {
    val colors = LocalDcColors.current
    val estimate = flowEstimateLabel(state.estimate)
    val report = state.lastReport
    // Of several canyons, the first one in large, then each of the others.
    val others = state.nextCanyons.map { next ->
        stringResource(
            R.string.outing_flow_of,
            next.canyon.name,
            flowEstimateLabel(next.estimate) ?: stringResource(R.string.outing_flow_unknown).lowercase(),
        )
    }
    val chainNote = others.takeIf { it.isNotEmpty() }?.let { listOf(canyonNames(state).first()) + it }?.joinToString("\n")
    when {
        estimate != null -> PlanTile(
            label = stringResource(R.string.outing_flow_estimate_label),
            value = estimate,
            valueColor = state.estimate?.shownColorLevel()?.let { dcFlowTextColor(it) } ?: colors.textPrimary,
            note = chainNote ?: report?.let { "${debitLevelShortLabel(it.niveau)}, ${reportedDayPhrase(it.date, state.today)}" }
                ?: stringResource(R.string.outing_flow_no_report),
            onClick = onClick,
        )

        report != null -> PlanTile(
            label = stringResource(R.string.outing_flow_report_label),
            value = debitLevelShortLabel(report.niveau),
            valueColor = if (report.niveau == NiveauDebit.INCONNU) colors.textPrimary else dcFlowTextColor(report.niveau),
            note = chainNote ?: reportedDayPhrase(report.date, state.today),
            onClick = onClick,
        )

        else -> PlanTile(
            label = stringResource(R.string.outing_flow_estimate_label),
            value = stringResource(R.string.outing_flow_unknown),
            note = chainNote ?: stringResource(R.string.outing_flow_no_report),
            onClick = onClick,
        )
    }
}

/** "Correct à gros": the flow estimated for the day of the outing. */
@Composable
internal fun flowEstimateLabel(estimate: DailyDebitPrediction?): String? = estimate?.let {
    estimate.likelyRange()?.let { debitRangeLabel(it) } ?: estimate.ordinalLevel?.let { debitLevelShortLabel(it) }
}

@Composable
private fun RowScope.WeatherTile(state: OutingPlanUiState, onClick: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val day = state.dayWeather
    val temperatures = listOfNotNull(day?.temperatureMinC, day?.temperatureMaxC).map { "${it.roundToInt()}°" }
    PlanTile(
        label = stringResource(R.string.weather_title),
        value = when (temperatures.size) {
            2 -> stringResource(R.string.prediction_range, temperatures[0], temperatures[1])
            1 -> temperatures.single()
            else -> NO_VALUE
        },
        note = if (day == null) {
            stringResource(if (state.isWeatherLoading) R.string.loading else R.string.outing_weather_missing)
        } else {
            val sky = stringResource(weatherConditionRes(day.condition))
            val rain = day.precipitationSumMm
            when {
                rain == null -> sky
                rain < DRY_DAY_MM -> stringResource(R.string.outing_weather_dry, sky)
                else -> "$sky, ${String.format(locale, if (rain < 10) "%.1f" else "%.0f", rain)} mm"
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun RowScope.SunsetTile(state: OutingPlanUiState, moment: OutingMoment, timeFormatter: DateTimeFormatter, onClick: () -> Unit) {
    val daylight = state.daylight
    val canyonEnd = state.schedule?.lastDescentEnd?.estimate
    val late = daylight is DaylightCheck.Late
    PlanTile(
        label = stringResource(R.string.outing_sunset_label),
        value = state.sunset?.format(timeFormatter) ?: NO_VALUE,
        note = when {
            late -> stringResource(R.string.outing_sunset_late)

            moment == OutingMoment.DESCENT && canyonEnd != null ->
                stringResource(R.string.outing_sunset_canyon_end, canyonEnd.format(timeFormatter))

            daylight is DaylightCheck.Ok -> {
                val latest = daylight.latestDescentStart?.takeIf { !daylight.isComfortable }
                if (latest != null) {
                    stringResource(R.string.outing_sunset_start_before, latest.format(timeFormatter))
                } else {
                    stringResource(R.string.outing_sunset_margin, formatDuration(daylight.margin))
                }
            }

            else -> stringResource(R.string.outing_times_unknown)
        },
        noteColor = if (late) MaterialTheme.colorScheme.error else LocalDcColors.current.textSecondary,
        onClick = onClick,
    )
}

/** When the relative worries, and whether one knows; before the outing is confirmed, how the time is counted. */
@Composable
private fun RowScope.AlertTile(state: OutingPlanUiState, timeFormatter: DateTimeFormatter, onClick: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val saved = state.savedOuting
    val otherDay = state.alertAt?.toLocalDate()?.takeIf { it != state.choices.date }?.let { shortDate(it, locale) }
    val note = when {
        saved == null -> stringResource(R.string.outing_summary_alert_margin, state.choices.alertMarginHours)
        saved.relativeInformed -> stringResource(R.string.outing_alert_told)
        else -> stringResource(R.string.outing_alert_untold)
    }
    DcHint(
        hint = Hint.PLAN_ALERT,
        title = stringResource(R.string.outing_summary_alert),
        text = stringResource(R.string.hint_plan_alert_body),
        modifier = Modifier.weight(1f).fillMaxHeight(),
    ) {
        Row {
            PlanTile(
                label = stringResource(R.string.outing_alert_label),
                value = state.alertAt?.format(timeFormatter) ?: NO_VALUE,
                valueColor = MaterialTheme.colorScheme.error,
                note = listOfNotNull(otherDay, note).joinToString(" · "),
                onClick = onClick,
                modifier = Modifier.testTag(if (saved == null) TestTags.OUTING_ALERT_ROW else TestTags.OUTING_STATUS),
            )
        }
    }
}

/** Two tiles as tall as each other. */
@Composable
private fun TileRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/**
 * A figure of the plan. Drawn as those of the canyon page, with the chevron of the rows that open
 * something: the canyon page's figures only read, these ones open their details.
 */
@Composable
private fun RowScope.PlanTile(
    label: String,
    value: String,
    note: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    valueColor: Color = LocalDcColors.current.textPrimary,
    noteColor: Color = LocalDcColors.current.textSecondary,
) {
    DcCard(modifier = modifier.weight(1f).fillMaxHeight(), onClick = onClick, contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TileLabel(label)
            Text(value, style = LocalDcTypography.current.metricValue, color = valueColor)
            TileNote(note, color = noteColor)
        }
    }
}

@Composable
private fun TileLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(),
            style = LocalDcTypography.current.metricLabel,
            color = LocalDcColors.current.textMuted,
            // A long word ("Sonnenuntergang") gets smaller rather than cut.
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = LocalDcTypography.current.metricLabel.fontSize),
            modifier = Modifier.weight(1f),
        )
        Chevron()
    }
}

@Composable
private fun TileNote(text: String, color: Color = LocalDcColors.current.textSecondary) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}

/** "This opens": in the colour of the actions, on everything touched here. */
@Composable
internal fun Chevron(modifier: Modifier = Modifier) {
    Icon(
        Icons.Default.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = modifier.size(20.dp),
    )
}

/** A line of the plan that opens something: what it is, and where it stands. */
@Composable
internal fun PlanLine(
    icon: ImageVector,
    label: String,
    value: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
    valueColor: Color = LocalDcColors.current.textPrimary,
) {
    val colors = LocalDcColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.warning) }
        }
        value?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                textAlign = TextAlign.End,
            )
        }
        Chevron()
    }
}

@Composable
internal fun LineDivider() {
    HorizontalDivider(color = LocalDcColors.current.borderSubtle, modifier = Modifier.padding(horizontal = 14.dp))
}

private const val NO_TIME = "--:--"
private const val NO_VALUE = "–"

/** Below this, the forecast of the day is a dry one: a tenth of a millimetre wets nothing. */
private const val DRY_DAY_MM = 0.5

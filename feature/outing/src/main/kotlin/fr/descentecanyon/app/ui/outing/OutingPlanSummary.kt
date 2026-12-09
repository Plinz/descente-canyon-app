package fr.descentecanyon.app.ui.outing

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.DriveTimeSource
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.TimeWindow
import fr.descentecanyon.app.domain.model.WeatherCondition
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.common.startActivitySafely
import fr.descentecanyon.app.ui.components.EmergencyIconButton
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.debitRangeLabel
import fr.descentecanyon.app.ui.components.relativeDayPhrase
import fr.descentecanyon.app.ui.components.seasonPeriodsText
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.DcTimePickerDialog
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDateTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.roundToInt

/**
 * The answer first: when the group leaves, starts the descent and is back, when the relative
 * worries, then what may call the outing off (storm, night, flow).
 */
@Composable
internal fun SummaryCard(state: OutingPlanUiState, timeFormatter: DateTimeFormatter, onAlertClick: () -> Unit) {
    val schedule = state.schedule ?: return
    val colors = LocalDcColors.current
    val locale = LocalLocale.current.platformLocale
    DcCard(modifier = Modifier.fillMaxWidth().testTag(TestTags.OUTING_SUMMARY)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.outing_summary_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val place = state.place?.takeIf { schedule.leavePlace != null }
            if (place != null) {
                KeyTimeRow(
                    stringResource(R.string.outing_step_leave_place, place.name),
                    schedule.leavePlace?.let(TimeWindow::at),
                    timeFormatter,
                )
            } else {
                val meeting = if (state.withShuttle) R.string.outing_step_meeting_downstream else R.string.outing_step_arrive_parking
                KeyTimeRow(stringResource(meeting), TimeWindow.at(schedule.arriveParking), timeFormatter)
            }
            val names = canyonNames(state)
            val chained = state.nextCanyons.isNotEmpty()
            KeyTimeRow(descentStartLabel(names[0], chained), schedule.descentStart, timeFormatter, showRange = false)
            schedule.nextCanyons.forEachIndexed { index, next ->
                KeyTimeRow(descentStartLabel(names[index + 1], chained), next.descentStart, timeFormatter, showRange = false)
            }
            KeyTimeRow(stringResource(R.string.outing_step_back), schedule.backAtCar, timeFormatter, emphasized = true)
            state.alertAt?.let { alertAt ->
                DcHint(
                    hint = Hint.PLAN_ALERT,
                    title = stringResource(R.string.outing_summary_alert),
                    text = stringResource(R.string.hint_plan_alert_body),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onAlertClick)
                            .testTag(TestTags.OUTING_ALERT_ROW),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            alertAt.toLocalTime().format(timeFormatter),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.width(TIME_COLUMN),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.outing_summary_alert),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                alertDetail(state),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = stringResource(R.string.outing_alert_margin),
                            tint = colors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.borderSubtle)
            Signals(state, timeFormatter)
        }
    }
}

/** "retour au plus tard + 2 h", with its day when it is another one, the delay given during the outing or the full day assumed. */
@Composable
private fun alertDetail(state: OutingPlanUiState): String = buildList {
    val locale = LocalLocale.current.platformLocale
    state.alertAt?.toLocalDate()?.takeIf { it != state.choices.date }?.let { day ->
        add(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day))
    }
    add(
        if (state.schedule?.backAtCar == null) {
            stringResource(R.string.outing_summary_alert_full_day, state.choices.alertMarginHours)
        } else {
            stringResource(R.string.outing_summary_alert_margin, state.choices.alertMarginHours)
        },
    )
    if (state.choices.alertDelayMinutes > 0) {
        add(stringResource(R.string.outing_summary_alert_delayed, formatMinutes(state.choices.alertDelayMinutes.toLong())))
    }
}.joinToString(" · ")

@Composable
private fun KeyTimeRow(
    label: String,
    window: TimeWindow?,
    timeFormatter: DateTimeFormatter,
    emphasized: Boolean = false,
    showRange: Boolean = true,
) {
    val colors = LocalDcColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = window?.estimate?.toLocalTime()?.format(timeFormatter) ?: "--:--",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.SemiBold,
            modifier = Modifier.width(TIME_COLUMN),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Normal)
            when {
                window == null -> Text(
                    stringResource(R.string.outing_step_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )

                showRange && window.earliest != window.latest -> Text(
                    stringResource(
                        R.string.outing_window,
                        window.earliest.toLocalTime().format(timeFormatter),
                        window.latest.toLocalTime().format(timeFormatter),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

/** What may call the outing off or shorten it: storm, the forecast, daylight left and the flow. */
@Composable
private fun Signals(state: OutingPlanUiState, timeFormatter: DateTimeFormatter) {
    val colors = LocalDcColors.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val day = state.dayWeather
        when {
            day?.condition == WeatherCondition.THUNDERSTORM -> {
                SignalRow(
                    Icons.Default.WarningAmber,
                    stringResource(R.string.outing_conditions_storm),
                    MaterialTheme.colorScheme.error,
                    bold = true,
                )
                SignalRow(weatherIcon(day.condition), forecastText(resources, day, locale), colors.textSecondary)
            }

            day != null -> SignalRow(weatherIcon(day.condition), forecastText(resources, day, locale), colors.textSecondary)

            else -> {
                // Without a GPS point there is no forecast at all, whatever the day.
                val unlocated = state.canyon?.isLocated == false
                SignalRow(
                    weatherIcon(WeatherCondition.UNKNOWN),
                    stringResource(if (unlocated) R.string.outing_conditions_no_position else R.string.outing_conditions_no_forecast),
                    colors.textMuted,
                )
            }
        }
        // A cold day: the water of a torrent is then icy, whatever the flow.
        day?.temperatureMaxC?.takeIf { it < COLD_DAY_MAX_C }?.let { max ->
            SignalRow(Icons.Default.AcUnit, stringResource(R.string.outing_conditions_cold, "${max.roundToInt()}°"), colors.warning)
        }
        DaylightSignals(state, timeFormatter)
        (state.season as? SeasonCheck.OffSeason)?.let { season ->
            val month = { m: Month -> m.getDisplayName(TextStyle.FULL_STANDALONE, locale) }
            SignalRow(
                Icons.Default.EventBusy,
                stringResource(
                    R.string.outing_conditions_off_season,
                    month(season.month),
                    season.reportsInMonth,
                    season.totalReports,
                    seasonPeriodsText(season.season),
                ),
                colors.warning,
                modifier = Modifier.testTag(TestTags.OUTING_OFF_SEASON),
            )
        }
        val flow = buildList {
            state.estimate?.let { estimate ->
                val label = estimate.likelyRange()?.let { debitRangeLabel(it) } ?: estimate.ordinalLevel?.let { debitLevelLabel(it) }
                label?.let { add(stringResource(R.string.outing_conditions_estimate, it)) }
            }
            state.lastReport?.let { report ->
                add(
                    stringResource(
                        R.string.outing_conditions_last_report,
                        debitLevelLabel(report.niveau),
                        relativeDayPhrase(report.date, state.today),
                    ),
                )
            }
        }
        if (flow.isNotEmpty()) SignalRow(Icons.Default.WaterDrop, flow.joinToString("\n"), colors.textSecondary)
    }
}

@Composable
private fun SignalRow(icon: ImageVector, text: String, color: Color, modifier: Modifier = Modifier, bold: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = if (bold) color else LocalDcColors.current.textPrimary,
            modifier = modifier,
        )
    }
}

@Composable
private fun DaylightSignals(state: OutingPlanUiState, timeFormatter: DateTimeFormatter) {
    val colors = LocalDcColors.current
    val tag = Modifier.testTag(TestTags.OUTING_DAYLIGHT)
    when (val daylight = state.daylight) {
        // Hours of daylight left: nothing to watch.
        is DaylightCheck.Ok -> if (!daylight.isComfortable) {
            SignalRow(
                Icons.Default.WbTwilight,
                stringResource(R.string.outing_daylight_ok, formatDuration(daylight.margin), daylight.sunset.format(timeFormatter)),
                colors.textSecondary,
                modifier = tag,
            )
            daylight.latestDescentStart?.let {
                SignalRow(
                    Icons.Default.Flag,
                    stringResource(R.string.outing_daylight_turn_around, it.format(timeFormatter)),
                    colors.textSecondary,
                )
            }
        }

        is DaylightCheck.Late -> {
            val latest = daylight.latestAnchor
            val place = state.place?.takeIf { state.schedule?.anchor == OutingAnchor.LEAVE_PLACE }
            val text = when {
                latest == null -> stringResource(R.string.outing_daylight_too_long, daylight.sunset.format(timeFormatter))

                place != null -> stringResource(
                    R.string.outing_daylight_late_place,
                    daylight.sunset.format(timeFormatter),
                    place.name,
                    latest.format(timeFormatter),
                )

                else -> stringResource(R.string.outing_daylight_late, daylight.sunset.format(timeFormatter), latest.format(timeFormatter))
            }
            SignalRow(Icons.Default.WarningAmber, text, MaterialTheme.colorScheme.error, bold = true, modifier = tag)
        }

        DaylightCheck.Unknown -> SignalRow(
            Icons.Default.Info,
            stringResource(R.string.outing_daylight_unknown),
            colors.textMuted,
            modifier = tag,
        )
    }
}

/** How long after the latest return the relative worries. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlertMarginDialog(state: OutingPlanUiState, onMarginSelected: (Int) -> Unit, onDismiss: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.outing_alert_margin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.outing_alert_margin_hint), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutingChoices.ALERT_MARGINS.forEach { hours ->
                        FilterChip(
                            selected = state.choices.alertMarginHours == hours,
                            onClick = { onMarginSelected(hours) },
                            label = { Text(stringResource(R.string.outing_alert_margin_value, hours)) },
                        )
                    }
                }
                state.alertAt?.let { alertAt ->
                    Text(
                        stringResource(R.string.outing_alert_time, timeOfOuting(alertAt, state.choices.date, locale)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

private val TIME_COLUMN = 64.dp

/** Below this maximum of the day (°C), the plan says to dress for cold water. */
private const val COLD_DAY_MAX_C = 10.0

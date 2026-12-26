package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.TimeWindow
import fr.descentecanyon.app.domain.model.VigilanceStatus
import fr.descentecanyon.app.domain.model.WeatherCondition
import fr.descentecanyon.app.ui.components.VigilanceGreen
import fr.descentecanyon.app.ui.components.color
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.debitRangeLabel
import fr.descentecanyon.app.ui.components.relativeDayPhrase
import fr.descentecanyon.app.ui.components.seasonPeriodsText
import fr.descentecanyon.app.ui.components.vigilanceHours
import fr.descentecanyon.app.ui.components.vigilanceIssuedAt
import fr.descentecanyon.app.ui.components.vigilanceLabel
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.roundToInt

/** The conditions of the outing in full, each with its date: what the tiles and the warnings of the plan sum up. */
@Composable
internal fun ConditionsSheet(state: OutingPlanUiState, onDismiss: () -> Unit) {
    OutingSheet(
        title = stringResource(R.string.outing_conditions_title),
        onDismiss = onDismiss,
        modifier = Modifier.testTag(TestTags.OUTING_CONDITIONS_SHEET),
    ) {
        Signals(state, rememberTimeFormatter())
    }
}

/** What may call the outing off or shorten it: storm, the forecast, daylight left and the flow. */
@Composable
private fun Signals(state: OutingPlanUiState, timeFormatter: DateTimeFormatter) {
    val colors = LocalDcColors.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.vigilance?.let { VigilanceSignal(it) }
        FlowSignal(state)
        val day = state.dayWeather
        val forecastAt = state.forecastAt?.let { stringResource(R.string.outing_forecast_at, dateTimeText(it, state)) }
        when {
            day?.condition == WeatherCondition.THUNDERSTORM -> {
                SignalRow(
                    Icons.Default.WarningAmber,
                    stringResource(R.string.outing_conditions_storm),
                    MaterialTheme.colorScheme.error,
                    bold = true,
                )
                Fact(weatherIcon(day.condition), forecastText(resources, day, locale), forecastAt)
            }

            day != null -> Fact(weatherIcon(day.condition), forecastText(resources, day, locale), forecastAt)

            else -> {
                // Without a GPS point there is no forecast at all, whatever the day.
                val unlocated = state.canyon?.isLocated == false
                SignalRow(
                    weatherIcon(WeatherCondition.UNKNOWN),
                    stringResource(
                        when {
                            unlocated -> R.string.outing_conditions_no_position
                            state.isWeatherLoading -> R.string.loading
                            else -> R.string.outing_conditions_no_forecast
                        },
                    ),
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
    }
}

/** Météo-France's vigilance during the outing, with the time of the bulletin. */
@Composable
internal fun VigilanceSignal(vigilance: OutingVigilance) {
    val resources = LocalResources.current
    val colors = LocalDcColors.current
    val issued = vigilanceIssuedAt(resources, vigilance.issuedAt, vigilance.readAt)
    val status = vigilance.status
    val dot: Color
    val title: String
    val note: String
    when (status) {
        is VigilanceStatus.Warned -> {
            dot = status.worst.level.color
            title = stringResource(
                R.string.outing_vigilance_during,
                vigilanceLabel(resources, status.worst),
                vigilanceHours(resources, status.worst, vigilance.readAt),
            )
            val source = stringResource(R.string.vigilance_source, status.worst.department, issued)
            note = if (status.isCurrent) source else "$source\n${stringResource(R.string.vigilance_older)}"
        }

        VigilanceStatus.Green -> {
            dot = VigilanceGreen
            title = stringResource(R.string.outing_vigilance_green)
            note = stringResource(R.string.outing_vigilance_green_note, vigilance.departments, issued)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag(TestTags.OUTING_VIGILANCE)) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.size(14.dp), shape = CircleShape, color = dot, border = BorderStroke(1.dp, colors.textMuted)) {}
        }
        Column {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (status is VigilanceStatus.Warned) FontWeight.SemiBold else FontWeight.Normal,
                color = colors.textPrimary,
            )
            Text(note, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
    }
}

@Composable
private fun SignalRow(icon: ImageVector, text: String, color: Color, modifier: Modifier = Modifier, bold: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = if (bold) color else LocalDcColors.current.textPrimary,
            modifier = modifier,
        )
    }
}

/** When the sun sets on the outing, and by when to be at the car park, or to leave the place, to end by day. */
@Composable
internal fun daylightLateText(state: OutingPlanUiState, daylight: DaylightCheck.Late, timeFormatter: DateTimeFormatter): String {
    val latest = daylight.latestAnchor
    val place = state.place?.takeIf { state.schedule?.anchor == OutingAnchor.LEAVE_PLACE }
    val sunset = daylight.sunset.format(timeFormatter)
    return when {
        latest == null -> stringResource(R.string.outing_daylight_too_long, sunset)
        place != null -> stringResource(R.string.outing_daylight_late_place, sunset, place.name, latest.format(timeFormatter))
        else -> stringResource(R.string.outing_daylight_late, sunset, latest.format(timeFormatter))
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
            val text = daylightLateText(state, daylight, timeFormatter)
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

/** Below this maximum of the day (°C), the plan says to dress for cold water. */
private const val COLD_DAY_MAX_C = 10.0

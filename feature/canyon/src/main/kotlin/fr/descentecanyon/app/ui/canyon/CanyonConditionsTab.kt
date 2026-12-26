package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonEdfPracticability
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.EdfPracticabilityCondition
import fr.descentecanyon.app.domain.model.FlowRegulation
import fr.descentecanyon.app.domain.model.FlowTrend
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.model.NearbyCanyon
import fr.descentecanyon.app.domain.model.isAddedInApp
import fr.descentecanyon.app.ui.components.debitRangeWord
import fr.descentecanyon.app.ui.components.rememberNow
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What the Conditions tab and its sheets show of a canyon. */
internal class ConditionsData(
    val detail: CanyonDetail,
    val edfStatus: CanyonEdfPracticability?,
    val isLoadingEdfStatus: Boolean,
    val edfStatusError: String?,
    val edfStatusSourceUrl: String?,
    val weather: CanyonWeather?,
    val isLoadingWeather: Boolean,
    val weatherError: String?,
    val predictions: CanyonDebitPredictions?,
    val isLoadingPredictions: Boolean,
    val predictionError: String?,
    val seasonality: CanyonSeasonality?,
    val vigilance: CanyonVigilance? = null,
) {
    /** A canyon without a position, or added in the app, has no estimate nor river. */
    val hasEstimate: Boolean get() = detail.isLocated && !detail.canyon.isAddedInApp

    /** Measured, not estimated: a row of its own. */
    val river: MeasuredRiverFlow? get() = predictions?.measuredFlow?.takeIf { hasEstimate && it.shownFlowM3s != null }

    val months: CanyonSeasonality? get() = seasonality?.takeIf { it.hasDescents }
}

/** The details a row of the tab opens. */
internal enum class ConditionsSheet { VIGILANCE, ESTIMATE, RIVER, WEATHER, EDF, SEASON }

/**
 * The Conditions tab: can it be done now. The warnings together, the flow estimated, then a line per
 * subject that opens its details in a sheet, and the canyons around.
 */
internal fun LazyListScope.conditionsItems(
    data: ConditionsData,
    onOpenSheet: (ConditionsSheet) -> Unit,
    nearbyCanyons: List<NearbyCanyon>,
    nearbyEstimates: Map<Int, DailyDebitPrediction>,
    onNearbyCanyonClick: (Int) -> Unit,
) {
    item(key = "alerts") { ConditionsAlerts(data) }
    if (data.hasEstimate && data.detail.canyon.isForbidden) {
        item(key = "forbidden") {
            ForbiddenEstimateCard(isRegulated = data.predictions?.flowRegulation == FlowRegulation.REGULATED)
        }
    } else if (data.hasEstimate) {
        item(key = "prediction") {
            CanyonDebitPredictionCard(
                predictions = data.predictions,
                isLoading = data.isLoadingPredictions,
                error = data.predictionError,
                onClick = { onOpenSheet(ConditionsSheet.ESTIMATE) },
            )
        }
    }
    if (!data.detail.isLocated) {
        item(key = "unlocated") { UnlocatedConditionsCard() }
    }
    if (data.detail.isLocated || data.months != null || data.edfStatusSourceUrl != null) {
        item(key = "subjects") { ConditionsRows(data, onOpenSheet) }
    }
    if (nearbyCanyons.isNotEmpty()) {
        item(key = "nearby") {
            NearbyCanyonsSection(nearby = nearbyCanyons, estimates = nearbyEstimates, onCanyonClick = onNearbyCanyonClick)
        }
    }
}

/** In the place of the flow estimate on a forbidden canyon; what is measured stays below. */
@Composable
private fun ForbiddenEstimateCard(isRegulated: Boolean) {
    val error = MaterialTheme.colorScheme.error
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(TestTags.DETAIL_FORBIDDEN_ESTIMATE),
        shape = MaterialTheme.shapes.medium,
        color = error.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, error.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.Block, contentDescription = null, tint = error)
            Column {
                Text(
                    text = stringResource(R.string.conditions_forbidden_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = error,
                )
                Text(stringResource(R.string.conditions_forbidden_no_estimate), style = MaterialTheme.typography.bodyMedium)
                // Said by the estimate card elsewhere, and still true of the river measured below.
                if (isRegulated) Text(stringResource(R.string.conditions_regulated_short), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Every warning of the tab in one place, a line each. */
@Composable
private fun ConditionsAlerts(data: ConditionsData) {
    val alerts = buildList {
        data.weather?.takeIf { data.detail.isLocated }?.let { weather ->
            // Times of the forecast are those of the weather point.
            val now = rememberNow(weather.zoneId)
            stormWarningText(weather, now)?.let(::add)
            heavyRainWarningText(weather, now)?.let(::add)
        }
        when (data.predictions?.flowRegulation?.takeIf { data.hasEstimate }) {
            FlowRegulation.RELEASES -> add(stringResource(R.string.conditions_alert_releases))
            FlowRegulation.EXIT_RELEASES -> add(stringResource(R.string.conditions_alert_exit))
            FlowRegulation.REGULATED, null -> Unit
        }
        data.edfStatus?.let { status ->
            val redAt = status.trend?.redReachedAt
            if (status.state == EdfPracticabilityCondition.NOT_APPROPRIATE) {
                add(stringResource(R.string.conditions_alert_edf_high))
            } else if (redAt != null) {
                val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
                    .withLocale(LocalLocale.current.platformLocale)
                    .format(redAt.atZone(ZoneId.systemDefault()))
                add(stringResource(R.string.conditions_alert_edf_red, time))
            }
            if (status.hasPublishedEventInProgress) add(stringResource(R.string.conditions_alert_edf_event))
        }
    }
    if (alerts.isEmpty()) return
    val warning = LocalDcColors.current.warning
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(TestTags.DETAIL_CONDITIONS_ALERTS),
        shape = MaterialTheme.shapes.medium,
        color = warning.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, warning.copy(alpha = 0.6f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            alerts.forEach { text ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, modifier = Modifier.size(20.dp), tint = warning)
                    Text(text = text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ConditionsRows(data: ConditionsData, onOpenSheet: (ConditionsSheet) -> Unit) {
    val rows = buildList<@Composable () -> Unit> {
        data.river?.let { flow -> add { RiverRow(flow) { onOpenSheet(ConditionsSheet.RIVER) } } }
        if (data.detail.isLocated) add { WeatherRow(data) { onOpenSheet(ConditionsSheet.WEATHER) } }
        if (data.edfStatusSourceUrl != null) add { EdfRow(data) { onOpenSheet(ConditionsSheet.EDF) } }
        data.months?.let { months -> add { SeasonRow(months) { onOpenSheet(ConditionsSheet.SEASON) } } }
    }
    if (rows.isEmpty()) return
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            row()
        }
    }
}

@Composable
private fun ConditionRow(
    label: String,
    testTag: String,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag)
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
        trailing()
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RowValue(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun RowNote(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RiverRow(flow: MeasuredRiverFlow, onClick: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val shown = flow.shownFlowM3s ?: return
    val away = flow.neighbourKm
    ConditionRow(
        label = when {
            flow.isNeighbour && away != null -> stringResource(R.string.conditions_river_neighbour_km, formatKm(away, locale))
            flow.isNeighbour -> stringResource(R.string.prediction_gauge_title_neighbour)
            else -> stringResource(R.string.prediction_gauge_title)
        },
        testTag = TestTags.DETAIL_CONDITIONS_RIVER,
        onClick = onClick,
        trailing = { RiverSparkline(flow, Modifier.width(THUMBNAIL_WIDTH).height(THUMBNAIL_HEIGHT)) },
    ) {
        RowValue(
            if (flow.measuredAt != null && flow.flowM3s != null) {
                stringResource(R.string.prediction_gauge_now, formatFlow(shown, locale))
            } else {
                stringResource(R.string.prediction_gauge_yesterday, formatFlow(shown, locale))
            },
        )
        flow.trend?.let { trend ->
            Text(
                text = stringResource(
                    when (trend) {
                        FlowTrend.RISING -> R.string.prediction_gauge_rising
                        FlowTrend.FALLING -> R.string.prediction_gauge_falling
                        FlowTrend.STEADY -> R.string.prediction_gauge_steady
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                // A rise is what matters for safety.
                color = if (trend == FlowTrend.RISING) LocalDcColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RiverVerdict(flow)
    }
}

@Composable
private fun WeatherRow(data: ConditionsData, onClick: () -> Unit) {
    val weather = data.weather
    val now = weather?.let { rememberNow(it.zoneId) }
    val sunset = now?.let { weather?.dayOf(it.toLocalDate())?.sunset }
    ConditionRow(
        label = sunset?.let {
            val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalLocale.current.platformLocale)
            stringResource(R.string.conditions_weather_sunset, it.format(formatter))
        } ?: stringResource(R.string.weather_title),
        testTag = TestTags.DETAIL_CONDITIONS_WEATHER,
        onClick = onClick,
    ) {
        if (weather != null && now != null) {
            val rain = remember(weather, now) { weather.rainAround(now) }
            RowValue(
                stringResource(
                    R.string.conditions_rain_summary,
                    rainTotalText(rain.past, rain.pastTotalMm),
                    rainTotalText(rain.next, rain.nextTotalMm),
                ),
            )
            if (weather.isFromCache) CachedForecastLine(weather, isRefreshing = data.isLoadingWeather)
        } else if (data.isLoadingWeather) {
            RowNote(stringResource(R.string.weather_loading))
        } else {
            RowNote(data.weatherError?.takeIf { it.isNotBlank() } ?: stringResource(R.string.weather_unavailable))
        }
    }
}

/** Past that age, the time of the reservoir's last measure is said on the row. */
private val EDF_RECENT: Duration = Duration.ofHours(2)

@Composable
private fun EdfRow(data: ConditionsData, onClick: () -> Unit) {
    ConditionRow(label = stringResource(R.string.edf_status_title), testTag = TestTags.DETAIL_CONDITIONS_EDF, onClick = onClick) {
        val status = data.edfStatus
        when {
            status != null -> {
                RowValue(edfRowText(status))
                val now = rememberNow(ZoneId.systemDefault()).atZone(ZoneId.systemDefault()).toInstant()
                status.lastSample?.recordedAt?.takeIf { it.isBefore(now.minus(EDF_RECENT)) }?.let { measuredAt ->
                    RowNote(stringResource(R.string.edf_status_updated_at, measureTime(measuredAt, LocalLocale.current.platformLocale)))
                }
            }

            data.isLoadingEdfStatus -> RowNote(stringResource(R.string.edf_status_loading))

            else -> RowNote(data.edfStatusError ?: stringResource(R.string.edf_status_unavailable))
        }
    }
}

@Composable
private fun SeasonRow(seasonality: CanyonSeasonality, onClick: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val season = seasonality.season()
    ConditionRow(
        label = stringResource(R.string.season_title),
        testTag = TestTags.DETAIL_SEASON,
        onClick = onClick,
        trailing = {
            SeasonSparkbars(seasonality.profiles, LocalDate.now().month, Modifier.width(THUMBNAIL_WIDTH).height(THUMBNAIL_HEIGHT))
        },
    ) {
        if (season != null) {
            RowValue(seasonLine(season, locale))
            season.usualFlow?.let { RowNote(stringResource(R.string.season_usual_flow, debitRangeWord(it))) }
        } else {
            RowValue(pluralStringResource(R.plurals.season_month_descents, seasonality.descentCount, seasonality.descentCount))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConditionsDetailSheet(
    sheet: ConditionsSheet,
    data: ConditionsData,
    onOpenPredictionInfo: () -> Unit,
    onOpenRiverInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // The colour of the tab's cards, which the charts and tiles are drawn on.
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
                .testTag(TestTags.DETAIL_CONDITIONS_SHEET),
        ) {
            when (sheet) {
                ConditionsSheet.VIGILANCE -> data.vigilance?.let { CanyonVigilanceDetails(it) }

                ConditionsSheet.ESTIMATE -> CanyonDebitPredictionDetails(
                    predictions = data.predictions,
                    isLoading = data.isLoadingPredictions,
                    error = data.predictionError,
                    onInfoClick = onOpenPredictionInfo,
                    weather = data.weather,
                )

                ConditionsSheet.RIVER -> data.river?.let { CanyonRiverDetails(it, onInfoClick = onOpenRiverInfo) }

                ConditionsSheet.WEATHER -> CanyonWeatherDetails(
                    weather = data.weather,
                    isLoading = data.isLoadingWeather,
                    error = data.weatherError,
                )

                ConditionsSheet.EDF -> data.edfStatusSourceUrl?.let { url ->
                    CanyonEdfDetails(
                        status = data.edfStatus,
                        isLoading = data.isLoadingEdfStatus,
                        error = data.edfStatusError,
                        sourceUrl = url,
                    )
                }

                ConditionsSheet.SEASON -> data.months?.let { CanyonSeasonDetails(seasonality = it, today = LocalDate.now()) }
            }
        }
    }
}

private val THUMBNAIL_WIDTH = 72.dp
private val THUMBNAIL_HEIGHT = 40.dp

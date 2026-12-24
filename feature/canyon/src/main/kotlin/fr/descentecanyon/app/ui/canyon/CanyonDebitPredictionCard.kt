package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.FlowRegulation
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.PredictionConfidence
import fr.descentecanyon.app.ui.common.estimateDayLabel
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.components.debitRangeLabel
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.dcFlowColor
import fr.descentecanyon.app.ui.design.dcFlowTextColor
import fr.descentecanyon.app.ui.test.TestTags
import fr.descentecanyon.app.ui.theme.DebitCorrect
import fr.descentecanyon.app.ui.theme.DebitFilet
import fr.descentecanyon.app.ui.theme.DebitGros
import fr.descentecanyon.app.ui.theme.DebitInconnu
import fr.descentecanyon.app.ui.theme.DebitSec
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** The estimated days at a glance; a tap opens [CanyonDebitPredictionDetails]. */
@Composable
internal fun CanyonDebitPredictionCard(
    predictions: CanyonDebitPredictions?,
    isLoading: Boolean,
    error: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(TestTags.DETAIL_CONDITIONS_ESTIMATE),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.prediction_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PredictionSummaryLine(predictions = predictions, isLoading = isLoading, error = error)
            // Releases are among the warnings above the card; a regulated flow stays a plain note.
            if (predictions?.flowRegulation == FlowRegulation.REGULATED) {
                Text(
                    text = stringResource(R.string.conditions_regulated_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (predictions?.isFromCache == true) {
                EarlierEstimateLine(predictions, isRefreshing = isLoading)
            }
        }
    }
}

/** Each estimated day with its gauge, confidence and risk, then what the estimate does not see. */
@Composable
internal fun CanyonDebitPredictionDetails(
    predictions: CanyonDebitPredictions?,
    isLoading: Boolean,
    error: String?,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** The forecast of the canyon, to say when heavy rain falls on an estimated day. */
    weather: CanyonWeather? = null,
) {
    // Reports drive the estimate and few people report in a flood: it barely follows the rain of
    // the day itself, so heavy rain is said next to it.
    val heavyRainOnEstimatedDays = predictions?.predictions?.any { prediction ->
        (weather?.dayOf(prediction.date)?.precipitationSumMm ?: 0.0) >= CanyonWeather.HEAVY_RAIN_DAY_MM
    } == true

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.prediction_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        if (predictions?.isFromCache == true) {
            EarlierEstimateLine(predictions, isRefreshing = isLoading)
        }
        when {
            // The estimate saved stays on screen while the fresh one is computed.
            predictions != null -> {
                predictions.predictions.forEachIndexed { index, prediction ->
                    if (index > 0) {
                        HorizontalDivider()
                    }
                    PredictionRow(
                        prediction = prediction,
                        ordinalCutpoints = predictions.ordinalCutpoints,
                        showScaleLabels = index == 0,
                    )
                }
            }

            isLoading || error == null -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                    Text(
                        text = stringResource(R.string.prediction_loading),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            else -> {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (heavyRainOnEstimatedDays) {
            Text(
                text = stringResource(R.string.prediction_heavy_rain_warning),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = LocalDcColors.current.warning,
            )
        }
        predictions?.flowRegulation?.let { FlowRegulationLine(it) }
        // What this estimate stands on is told there, with how the model works.
        OutlinedButton(
            onClick = onInfoClick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Insights, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = stringResource(R.string.prediction_info_cta), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * A dam, an intake or a hydro plant known on this canyon: the estimate does not see what it does.
 * Releases are said as a warning, a regulated flow as a plain note.
 */
@Composable
internal fun FlowRegulationLine(regulation: FlowRegulation, modifier: Modifier = Modifier) {
    val isWarning = regulation != FlowRegulation.REGULATED
    Text(
        text = stringResource(
            when (regulation) {
                FlowRegulation.RELEASES -> R.string.prediction_flow_regulation_releases
                FlowRegulation.EXIT_RELEASES -> R.string.prediction_flow_regulation_exit
                FlowRegulation.REGULATED -> R.string.prediction_flow_regulation_regulated
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (isWarning) FontWeight.SemiBold else null,
        color = if (isWarning) LocalDcColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Shown with the days still to come of an earlier file: no network, or no newer one yet. */
@Composable
internal fun EarlierEstimateLine(predictions: CanyonDebitPredictions, isRefreshing: Boolean) {
    val computedAt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        .withLocale(LocalLocale.current.platformLocale)
        .format(predictions.computedAt.atZone(ZoneId.systemDefault()))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (isRefreshing) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(
                if (isRefreshing) R.string.prediction_refreshing_cached else R.string.prediction_offline_cached,
                computedAt,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The estimated days side by side, or the loading or error state. */
@Composable
private fun PredictionSummaryLine(predictions: CanyonDebitPredictions?, isLoading: Boolean, error: String?) {
    if (predictions == null) {
        val shownError = error?.takeIf { !isLoading }
        Text(
            text = shownError?.ifBlank { stringResource(R.string.prediction_unavailable) }
                ?: stringResource(R.string.prediction_loading),
            style = MaterialTheme.typography.bodySmall,
            color = if (shownError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    // Same height for every tile when one value wraps ("Très gros à crue" on a narrow phone).
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        predictions.predictions.take(SUMMARY_DAYS).forEach { prediction ->
            PredictionCompactTile(
                label = estimateDayLabel(prediction.horizonDays, prediction.date),
                value = predictionSummaryValue(prediction),
                level = prediction.shownColorLevel(),
                fallbackColor = levelColor(prediction.level),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
    // Three tiles fit the width of a phone: the days after are in the details.
    predictions.predictions.drop(SUMMARY_DAYS).lastOrNull()?.let { last ->
        Text(
            text = stringResource(R.string.prediction_until_day, dayName(last.date)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val SUMMARY_DAYS = 3

/**
 * One day at a glance. A flood is the solid black of the flood badge in both themes: the
 * black written on the card was grey on the light theme and white on the dark one.
 */
@Composable
private fun PredictionCompactTile(label: String, value: String, level: NiveauDebit?, fallbackColor: Color, modifier: Modifier = Modifier) {
    val isFlood = level == NiveauDebit.CRUE
    val color = level?.let { dcFlowColor(it) } ?: fallbackColor
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = if (isFlood) color else color.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, if (isFlood) Color.White.copy(alpha = 0.55f) else color.copy(alpha = 0.42f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (isFlood) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = if (isFlood) Color.White else level?.let { dcFlowTextColor(it) } ?: fallbackColor,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun predictionSummaryValue(prediction: DailyDebitPrediction): String = prediction.likelyRange()?.let { debitRangeLabel(it) }
    ?: prediction.ordinalLevel?.let { debitLevelShortLabel(it) }
    ?: levelLabel(prediction.level)

/**
 * What is shown for one day of the details, in the colour of its highest level. A flood is a
 * black pill with white text, as the flood badges: black text would vanish on the dark theme.
 */
@Composable
private fun PredictionValue(prediction: DailyDebitPrediction, modifier: Modifier = Modifier) {
    val level = prediction.shownColorLevel()
    val text = predictionSummaryValue(prediction)
    if (level == NiveauDebit.CRUE) {
        Box(modifier = modifier, contentAlignment = Alignment.CenterEnd) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = dcFlowColor(level),
                contentColor = Color.White,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                )
            }
        }
    } else {
        Text(
            text = text,
            modifier = modifier,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = level?.let { dcFlowTextColor(it) } ?: levelColor(prediction.level),
            textAlign = TextAlign.End,
        )
    }
}

/** One day: the shown level or range, the gauge, then its confidence and the high-flow risk. */
@Composable
private fun PredictionRow(
    prediction: DailyDebitPrediction,
    ordinalCutpoints: List<Double>,
    showScaleLabels: Boolean,
    modifier: Modifier = Modifier,
) {
    val ordinalScore = prediction.ordinalScore
    val confidence = prediction.confidence()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = estimateDayLabel(prediction.horizonDays, prediction.date),
                style = MaterialTheme.typography.titleSmall,
            )
            PredictionValue(prediction = prediction, modifier = Modifier.weight(1f))
        }

        if (prediction.ordinalLevel != null && ordinalScore != null) {
            DebitOrdinalGauge(
                score = ordinalScore,
                ordinalCutpoints = ordinalCutpoints,
                showLabels = showScaleLabels,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            confidence?.let { ConfidenceLine(it) }
            HighFlowRiskLine(prediction)
        }
    }
}

/**
 * Probability of a high flow (GROS or above). Shown when it is not negligible, highlighted when the
 * selected policy flags the day as a high-flow risk even if the most likely level is lower.
 */
@Composable
private fun HighFlowRiskLine(prediction: DailyDebitPrediction) {
    val probability = prediction.probabilities[PredictedDebitLevel.HIGH] ?: return
    val flagged = prediction.level == PredictedDebitLevel.HIGH
    if (probability < HIGH_FLOW_RISK_DISPLAY_THRESHOLD && !flagged) return
    Text(
        text = stringResource(R.string.prediction_high_flow_risk, (probability * 100).roundToInt()),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (flagged) FontWeight.SemiBold else FontWeight.Normal,
        color = if (flagged) DebitGros else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private const val HIGH_FLOW_RISK_DISPLAY_THRESHOLD = 0.10

@Composable
private fun ConfidenceLine(confidence: PredictionConfidence) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(confidenceColor(confidence)),
        )
        Text(
            text = confidenceLabel(confidence),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The six levels as equal segments with the marker at the display score; the level names below when [showLabels]. */
@Composable
internal fun DebitOrdinalGauge(score: Double, ordinalCutpoints: List<Double>, showLabels: Boolean, modifier: Modifier = Modifier) {
    val trackShape = RoundedCornerShape(999.dp)
    val markerWidth = 6.dp
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(trackShape)
                    .border(1.dp, gaugeTrackBorderColor(), trackShape),
            ) {
                ORDINAL_GAUGE_LEVELS.forEach { gaugeLevel ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(ordinalColor(gaugeLevel)),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = (maxWidth - markerWidth) * ordinalGaugePositionFraction(score, ordinalCutpoints))
                    .width(markerWidth)
                    .height(20.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.inverseSurface)
                    .border(1.dp, MaterialTheme.colorScheme.surface, RoundedCornerShape(999.dp)),
            )
        }
        if (showLabels) {
            val labelStyle = MaterialTheme.typography.labelSmall
            Row(modifier = Modifier.fillMaxWidth()) {
                ORDINAL_GAUGE_LEVELS.forEach { gaugeLevel ->
                    Text(
                        text = debitLevelShortLabel(gaugeLevel),
                        modifier = Modifier.weight(1f),
                        style = labelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        // A sixth of the card is narrow: a long name ("Hochwasser") shrinks instead of being cut.
                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = labelStyle.fontSize),
                    )
                }
            }
        }
    }
}

@Composable
internal fun confidenceLabel(confidence: PredictionConfidence): String = when (confidence) {
    PredictionConfidence.HIGH -> stringResource(R.string.prediction_confidence_high)
    PredictionConfidence.MEDIUM -> stringResource(R.string.prediction_confidence_medium)
    PredictionConfidence.LOW -> stringResource(R.string.prediction_confidence_low)
}

@Composable
internal fun confidenceColor(confidence: PredictionConfidence): Color = when (confidence) {
    PredictionConfidence.HIGH -> DebitCorrect
    PredictionConfidence.MEDIUM -> DebitGros
    PredictionConfidence.LOW -> MaterialTheme.colorScheme.error
}

@Composable
private fun levelLabel(level: PredictedDebitLevel): String = when (level) {
    PredictedDebitLevel.LOW -> stringResource(R.string.prediction_level_low)
    PredictedDebitLevel.MEDIUM -> stringResource(R.string.prediction_level_medium)
    PredictedDebitLevel.HIGH -> stringResource(R.string.prediction_level_high)
}

@Composable
internal fun levelColor(level: PredictedDebitLevel): Color = when (level) {
    PredictedDebitLevel.LOW -> MaterialTheme.colorScheme.primary
    PredictedDebitLevel.MEDIUM -> dcFlowTextColor(NiveauDebit.CORRECT)
    PredictedDebitLevel.HIGH -> dcFlowTextColor(NiveauDebit.TRES_GROS)
}

private fun ordinalColor(level: NiveauDebit): Color = when (level) {
    NiveauDebit.SEC -> DebitSec
    NiveauDebit.FILET -> DebitFilet
    NiveauDebit.CORRECT -> DebitCorrect
    NiveauDebit.GROS -> DebitGros
    NiveauDebit.TRES_GROS -> DebitVeryHighRed
    NiveauDebit.CRUE -> Color.Black
    NiveauDebit.INCONNU -> DebitInconnu
}

internal fun ordinalGaugePositionFraction(score: Double, ordinalCutpoints: List<Double> = emptyList()): Float {
    if (ordinalCutpoints.size == ORDINAL_GAUGE_LEVELS.size - 1 && ordinalCutpoints.zipWithNext().all { (left, right) -> left < right }) {
        return ordinalGaugePositionFractionFromCutpoints(score, ordinalCutpoints)
    }
    val categoryCount = ORDINAL_GAUGE_LEVELS.size.toFloat()
    return ((score.coerceIn(0.0, 5.0).toFloat() + 0.5f) / categoryCount).coerceIn(0f, 1f)
}

private fun ordinalGaugePositionFractionFromCutpoints(score: Double, ordinalCutpoints: List<Double>): Float {
    val categoryCount = ORDINAL_GAUGE_LEVELS.size
    val bounds = listOf(0.0) + ordinalCutpoints + listOf(5.0)
    val clampedScore = score.coerceIn(bounds.first(), bounds.last())
    val index = ordinalCutpoints.indexOfFirst { clampedScore < it }.takeIf { it >= 0 } ?: (categoryCount - 1)
    val lower = bounds[index]
    val upper = bounds[index + 1]
    val localFraction = if (upper > lower) {
        ((clampedScore - lower) / (upper - lower)).coerceIn(0.0, 1.0)
    } else {
        0.5
    }
    return ((index + localFraction) / categoryCount).toFloat().coerceIn(0f, 1f)
}

@Composable
private fun gaugeTrackBorderColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)

private val ORDINAL_GAUGE_LEVELS = listOf(
    NiveauDebit.SEC,
    NiveauDebit.FILET,
    NiveauDebit.CORRECT,
    NiveauDebit.GROS,
    NiveauDebit.TRES_GROS,
    NiveauDebit.CRUE,
)

private val DebitVeryHighRed = Color(0xFFE53935)

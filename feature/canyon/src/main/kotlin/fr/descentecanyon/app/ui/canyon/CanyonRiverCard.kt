package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.FlowTrend
import fr.descentecanyon.app.domain.model.FlowZone
import fr.descentecanyon.app.domain.model.GaugeReport
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.model.RiverGaugeSource
import fr.descentecanyon.app.domain.model.UsualBand
import fr.descentecanyon.app.domain.model.ZonePosition
import fr.descentecanyon.app.domain.model.positionOf
import fr.descentecanyon.app.ui.components.debitRangeWord
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.dcFlowTextColor
import fr.descentecanyon.app.ui.test.TestTags
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

/**
 * The flow measured on the canyon's river, or on a neighbouring one: the latest value (or
 * yesterday's mean) with its trend, then the days before as a curve over the flows of each level
 * reported on the canyon, and the gauge. Without such levels, how the flow compares with the
 * gauge's usual days and what it measured on the latest reports. A river flow, never the canyon's:
 * it is said with it.
 */
@Composable
internal fun CanyonRiverDetails(flow: MeasuredRiverFlow, modifier: Modifier = Modifier, onInfoClick: (() -> Unit)? = null) {
    val locale = LocalLocale.current.platformLocale
    val shown = flow.shownFlowM3s ?: return
    val measuredAt = flow.measuredAt.takeIf { flow.flowM3s != null }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(
                    if (flow.isNeighbour) R.string.prediction_gauge_title_neighbour else R.string.prediction_gauge_title,
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            measuredAt?.let {
                Text(
                    text = measureTime(it, locale),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (measuredAt != null) {
                    stringResource(R.string.prediction_gauge_now, formatFlow(shown, locale))
                } else {
                    stringResource(R.string.prediction_gauge_yesterday, formatFlow(shown, locale))
                },
                style = if (measuredAt != null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            flow.trend?.let { TrendPill(it) }
        }
        RiverVerdict(flow)
        if (flow.hasChart()) {
            Text(
                text = stringResource(R.string.river_chart_legend_flow),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RiverChart(flow, Modifier.fillMaxWidth())
        if (flow.zones.isEmpty() && flow.reports.isNotEmpty()) ReportsAtGauge(flow.reports, locale)
        Text(
            text = stationLine(flow, locale),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = stringResource(noteRes(flow)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(sourceRes(flow.source)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // How to read it, and what this river stands on, are told there.
        onInfoClick?.let { onClick ->
            OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(TestTags.RIVER_INFO_CTA)) {
                Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(text = stringResource(R.string.river_info_cta), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** The flow against the canyon's levels at the gauge, else against the gauge's usual days. */
@Composable
internal fun RiverVerdict(flow: MeasuredRiverFlow) {
    flow.position?.let { ZoneVerdict(it) }
    flow.usualBand?.let { UsualVerdict(it) }
}

/** A rise is what matters for safety: it takes the warning colour. */
@Composable
private fun TrendPill(trend: FlowTrend) {
    val (icon, text) = when (trend) {
        FlowTrend.RISING -> Icons.AutoMirrored.Filled.TrendingUp to R.string.prediction_gauge_rising
        FlowTrend.FALLING -> Icons.AutoMirrored.Filled.TrendingDown to R.string.prediction_gauge_falling
        FlowTrend.STEADY -> Icons.AutoMirrored.Filled.TrendingFlat to R.string.prediction_gauge_steady
    }
    val color = if (trend == FlowTrend.RISING) LocalDcColors.current.warning else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = color)
            Text(text = stringResource(text), style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}

@Composable
private fun ZoneVerdict(position: ZonePosition) {
    val zone = position.zone
    // Beyond the reports, the level at that end names what the flow is beyond.
    val level = when (position) {
        is ZonePosition.Within -> if (zone.low == zone.high) {
            debitRangeWord(zone.low)
        } else {
            stringResource(R.string.prediction_range, debitRangeWord(zone.low), debitRangeWord(zone.high))
        }

        is ZonePosition.Below -> debitRangeWord(zone.low)

        is ZonePosition.Above -> debitRangeWord(zone.high)
    }
    val text = stringResource(
        when (position) {
            is ZonePosition.Within -> R.string.river_zone_within
            is ZonePosition.Below -> R.string.river_zone_below
            is ZonePosition.Above -> R.string.river_zone_above
        },
        level,
    )
    val color = dcFlowTextColor(if (position is ZonePosition.Below) zone.low else zone.high)
    Text(
        text = buildAnnotatedString {
            append(text)
            val start = text.indexOf(level)
            if (start >= 0) addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), start, start + level.length)
        },
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** Against the gauge's own days, in words only: the level colours are those of the canyon's reports. */
@Composable
private fun UsualVerdict(band: UsualBand) {
    val text = when (band) {
        UsualBand.VERY_LOW -> R.string.river_usual_very_low
        UsualBand.LOW -> R.string.river_usual_low
        UsualBand.USUAL -> R.string.river_usual_usual
        UsualBand.HIGH -> R.string.river_usual_high
        UsualBand.VERY_HIGH -> R.string.river_usual_very_high
    }
    val high = band == UsualBand.HIGH || band == UsualBand.VERY_HIGH
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (high) FontWeight.Bold else null,
        color = if (high) LocalDcColors.current.warning else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun ReportsAtGauge(reports: List<GaugeReport>, locale: Locale) {
    val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.river_reports_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        reports.forEach { report ->
            val level = debitRangeWord(report.level).replaceFirstChar { it.titlecase(locale) }
            val text = stringResource(
                R.string.river_reports_line,
                dayFormat.format(report.date),
                level,
                formatFlow(report.flowM3s, locale),
            )
            val color = dcFlowTextColor(report.level)
            Text(
                text = buildAnnotatedString {
                    append(text)
                    val start = text.indexOf(level)
                    if (start >= 0) addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), start, start + level.length)
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun noteRes(flow: MeasuredRiverFlow): Int = when {
    flow.isNeighbour && flow.zones.isNotEmpty() -> R.string.prediction_gauge_note_neighbour
    flow.isNeighbour -> R.string.prediction_gauge_note_neighbour_no_ranges
    flow.zones.isNotEmpty() -> R.string.prediction_gauge_note
    else -> R.string.prediction_gauge_note_no_ranges
}

@Composable
private fun stationLine(flow: MeasuredRiverFlow, locale: Locale): String {
    val km = flow.kmDownstream
    val away = flow.neighbourKm
    return when {
        flow.isNeighbour && away != null ->
            stringResource(R.string.prediction_gauge_station_neighbour_km, flow.stationName, formatKm(away, locale))

        flow.isNeighbour -> stringResource(R.string.prediction_gauge_station_neighbour, flow.stationName)

        flow.isUpstream -> stringResource(R.string.prediction_gauge_station_upstream, flow.stationName)

        km != null -> stringResource(R.string.prediction_gauge_station_downstream_km, flow.stationName, formatKm(km, locale))

        else -> stringResource(R.string.prediction_gauge_station_downstream, flow.stationName)
    }
}

private fun sourceRes(source: RiverGaugeSource): Int = when (source) {
    RiverGaugeSource.HUBEAU -> R.string.prediction_gauge_source
    RiverGaugeSource.SAIH_EBRO -> R.string.prediction_gauge_source_saih
    RiverGaugeSource.BAFU -> R.string.prediction_gauge_source_bafu
    RiverGaugeSource.ACA -> R.string.prediction_gauge_source_aca
    RiverGaugeSource.ARPA_PIEMONTE -> R.string.prediction_gauge_source_arpap
    RiverGaugeSource.ARPA_LOMBARDIA -> R.string.prediction_gauge_source_lombardia
    RiverGaugeSource.ARSO -> R.string.prediction_gauge_source_arso
    RiverGaugeSource.SAIH_GUADALQUIVIR -> R.string.prediction_gauge_source_guadalquivir
    RiverGaugeSource.HIDROSUR -> R.string.prediction_gauge_source_hidrosur
    RiverGaugeSource.EHYD -> R.string.prediction_gauge_source_ehyd
    RiverGaugeSource.BOLZANO -> R.string.prediction_gauge_source_bolzano
    RiverGaugeSource.VIGICRUES_REUNION -> R.string.prediction_gauge_source_vigicrues_reunion
}

/** "5,4", "0,62", "0,045", "37": two significant digits or more, in the user's language. */
internal fun formatFlow(m3s: Double, locale: Locale): String {
    val digits = when {
        m3s < 0.1 -> 3
        m3s < 1.0 -> 2
        m3s < 10.0 -> 1
        else -> 0
    }
    return NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(m3s)
}

internal fun formatKm(km: Double, locale: Locale): String = NumberFormat.getNumberInstance(locale).apply {
    maximumFractionDigits = if (km < 10.0) 1 else 0
}.format(km)

/** The time of today's measure, with its date when it is from another day. */
internal fun measureTime(at: Instant, locale: Locale): String {
    val local = at.atZone(ZoneId.systemDefault())
    val style = if (local.toLocalDate() == LocalDate.now()) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    } else {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    }
    return style.withLocale(locale).format(local)
}

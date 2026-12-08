package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.FlowTrend
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.model.RiverGaugeSource
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.design.dcFlowTextColor
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The flow measured on the canyon's river: the latest value (or yesterday's mean) with its trend
 * and the gauge, then, [detailed], the gauge flow on the days of the canyon's reports by level, the
 * levels holding today's value in bold. A river flow, never the canyon's: it is said with it.
 */
@Composable
internal fun MeasuredRiverFlowSection(flow: MeasuredRiverFlow, detailed: Boolean, modifier: Modifier = Modifier) {
    val locale = LocalLocale.current.platformLocale
    val shown = flow.shownFlowM3s ?: return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.WaterDrop,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.prediction_gauge_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val measuredAt = flow.measuredAt
            Text(
                text = if (flow.flowM3s != null && measuredAt != null) {
                    stringResource(R.string.prediction_gauge_now, formatFlow(shown, locale), measureTime(measuredAt, locale))
                } else {
                    stringResource(R.string.prediction_gauge_yesterday, formatFlow(shown, locale))
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            flow.trend?.let { trend -> TrendLabel(trend) }
        }
        Text(
            text = stationLine(flow, locale),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (detailed) {
            if (flow.reportRanges.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.prediction_gauge_ranges_title),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                val matching = flow.matchingLevels
                flow.reportRanges.forEach { range ->
                    val isNow = range.level in matching
                    Text(
                        text = pluralStringResource(
                            R.plurals.prediction_gauge_range,
                            range.reportCount,
                            debitLevelShortLabel(range.level),
                            formatFlow(range.lowM3s, locale),
                            formatFlow(range.highM3s, locale),
                            range.reportCount,
                        ) + if (isNow) " " + stringResource(R.string.prediction_gauge_range_now) else "",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isNow) FontWeight.Bold else null,
                        color = dcFlowTextColor(range.level),
                    )
                }
            }
            Text(
                text = stringResource(
                    if (flow.reportRanges.isNotEmpty()) R.string.prediction_gauge_note else R.string.prediction_gauge_note_no_ranges,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                text = stringResource(
                    when (flow.source) {
                        RiverGaugeSource.HUBEAU -> R.string.prediction_gauge_source
                        RiverGaugeSource.SAIH_EBRO -> R.string.prediction_gauge_source_saih
                        RiverGaugeSource.BAFU -> R.string.prediction_gauge_source_bafu
                        RiverGaugeSource.ACA -> R.string.prediction_gauge_source_aca
                        RiverGaugeSource.ARPA_PIEMONTE -> R.string.prediction_gauge_source_arpap
                        RiverGaugeSource.ARPA_LOMBARDIA -> R.string.prediction_gauge_source_lombardia
                        RiverGaugeSource.ARSO -> R.string.prediction_gauge_source_arso
                        RiverGaugeSource.SAIH_GUADALQUIVIR -> R.string.prediction_gauge_source_guadalquivir
                        RiverGaugeSource.HIDROSUR -> R.string.prediction_gauge_source_hidrosur
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TrendLabel(trend: FlowTrend) {
    val (icon, text) = when (trend) {
        FlowTrend.RISING -> Icons.AutoMirrored.Filled.TrendingUp to R.string.prediction_gauge_rising
        FlowTrend.FALLING -> Icons.AutoMirrored.Filled.TrendingDown to R.string.prediction_gauge_falling
        FlowTrend.STEADY -> Icons.AutoMirrored.Filled.TrendingFlat to R.string.prediction_gauge_steady
    }
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = stringResource(text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun stationLine(flow: MeasuredRiverFlow, locale: Locale): String {
    val km = flow.kmDownstream
    return when {
        flow.isUpstream -> stringResource(R.string.prediction_gauge_station_upstream, flow.stationName)
        km != null -> stringResource(R.string.prediction_gauge_station_downstream_km, flow.stationName, formatKm(km, locale))
        else -> stringResource(R.string.prediction_gauge_station_downstream, flow.stationName)
    }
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

private fun formatKm(km: Double, locale: Locale): String = NumberFormat.getNumberInstance(locale).apply {
    maximumFractionDigits = if (km < 10.0) 1 else 0
}.format(km)

/** The time of today's measure, with its date when it is from another day. */
private fun measureTime(at: Instant, locale: Locale): String {
    val local = at.atZone(ZoneId.systemDefault())
    val style = if (local.toLocalDate() == LocalDate.now()) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    } else {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    }
    return style.withLocale(locale).format(local)
}

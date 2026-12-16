package fr.descentecanyon.app.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.design.LocalDcColors
import kotlin.math.roundToInt

/** Where the two thumbs stand for these bounds: a missing bound is the end of the track. */
internal fun <T> rangePositions(stops: List<T>, min: T?, max: T?): ClosedFloatingPointRange<Float> {
    val start = min?.let(stops::indexOf)?.takeIf { it >= 0 } ?: 0
    val end = max?.let(stops::indexOf)?.takeIf { it >= 0 } ?: stops.lastIndex
    return start.toFloat()..end.toFloat()
}

/** The bounds chosen by the thumbs. A thumb at an end sets none: canyons without that value stay listed. */
internal fun <T> rangeBounds(stops: List<T>, positions: ClosedFloatingPointRange<Float>): Pair<T?, T?> {
    val start = positions.start.roundToInt()
    val end = positions.endInclusive.roundToInt()
    return stops[start].takeIf { start > 0 } to stops[end].takeIf { end < stops.lastIndex }
}

/** The chosen range in words, or null when it covers every value. */
internal fun <T> rangeSummary(stops: List<T>, positions: ClosedFloatingPointRange<Float>, format: (T) -> String): String? {
    val start = positions.start.roundToInt()
    val end = positions.endInclusive.roundToInt()
    return when {
        start == 0 && end == stops.lastIndex -> null
        start == end -> format(stops[start])
        start == 0 -> "≤ " + format(stops[end])
        end == stops.lastIndex -> "≥ " + format(stops[start])
        else -> format(stops[start]) + " – " + format(stops[end])
    }
}

/** A range among a few ordered [stops], with two thumbs. The search changes once a thumb is released. */
@Composable
internal fun <T> RangeSliderRow(
    label: String,
    stops: List<T>,
    min: T?,
    max: T?,
    format: (T) -> String,
    onChange: (T?, T?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalDcColors.current
    var positions by remember(min, max) { mutableStateOf(rangePositions(stops, min, max)) }
    val summary = rangeSummary(stops, positions, format)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
            Text(
                summary ?: stringResource(R.string.search_filter_any),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (summary == null) colors.textMuted else colors.primaryAction,
            )
        }
        RangeSlider(
            value = positions,
            onValueChange = { positions = it },
            valueRange = 0f..stops.lastIndex.toFloat(),
            steps = (stops.size - 2).coerceAtLeast(0),
            enabled = enabled,
            onValueChangeFinished = {
                val (from, to) = rangeBounds(stops, positions)
                onChange(from, to)
            },
            colors = SliderDefaults.colors(activeTickColor = colors.surfaceBase, inactiveTickColor = colors.borderSubtle),
        )
    }
}

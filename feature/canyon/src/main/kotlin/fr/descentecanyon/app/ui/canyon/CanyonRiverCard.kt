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

/** The curve of [CanyonRiverDetails] in a thumbnail: the same scale and zone colours, no text. */
@Composable
internal fun RiverSparkline(flow: MeasuredRiverFlow, modifier: Modifier = Modifier) {
    val points = flow.curvePoints()
    if (points.size < 2) return
    val lineColor = MaterialTheme.colorScheme.onSurface
    val zones = flow.zones.map { Triple(it, dcFlowTextColor(it.low), dcFlowTextColor(it.high)) }
    val scale = LogScale.of(points.map { it.flowM3s }, flow.zones)
    val end = LocalDate.now()
    val start = minOf(points.first().date, end.minusDays(MIN_CHART_DAYS))
    Canvas(modifier = modifier) {
        val inset = 3.dp.toPx()
        fun y(value: Double) = size.height - inset - scale.fraction(value) * (size.height - 2 * inset)
        val days = (end.toEpochDay() - start.toEpochDay()).coerceAtLeast(1)
        fun x(date: LocalDate) = (size.width - inset) * (date.toEpochDay() - start.toEpochDay()) / days
        zones.forEach { (zone, lowColor, highColor) ->
            val zoneBottom = y(zone.fromM3s)
            val zoneTop = zone.toM3s?.let(::y) ?: 0f
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(highColor.copy(alpha = ZONE_ALPHA), lowColor.copy(alpha = ZONE_ALPHA)),
                    startY = zoneTop,
                    endY = zoneBottom,
                ),
                topLeft = Offset(0f, zoneTop),
                size = Size(size.width, (zoneBottom - zoneTop).coerceAtLeast(1f)),
            )
        }
        val path = Path()
        points.forEachIndexed { index, point ->
            val follows = index > 0 && point.date.toEpochDay() - points[index - 1].date.toEpochDay() <= 1
            if (follows) path.lineTo(x(point.date), y(point.flowM3s)) else path.moveTo(x(point.date), y(point.flowM3s))
        }
        drawPath(path, lineColor, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(lineColor, radius = inset, center = Offset(x(points.last().date), y(points.last().flowM3s)))
    }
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

/**
 * The daily means and the latest measure on a logarithmic scale, over a band per zone: a trickle and
 * a flood are a factor of a hundred apart. The vertical axis is in m³/s, the level of each band named
 * at the right; a flow is also read by touching the curve. A figure under every second day, today
 * at the right. Beyond the flows of every report, no band. With [annotated], the numbers of the
 * explanation screen mark the axes, a band and the latest measure.
 */
@Composable
internal fun RiverChart(flow: MeasuredRiverFlow, modifier: Modifier = Modifier, annotated: Boolean = false) {
    val points = flow.curvePoints()
    if (!flow.hasChart()) return
    val locale = LocalLocale.current.platformLocale
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val lineColor = MaterialTheme.colorScheme.onSurface
    val haloColor = MaterialTheme.colorScheme.surfaceVariant
    val badgeColor = MaterialTheme.colorScheme.primary
    val onBadgeColor = MaterialTheme.colorScheme.onPrimary
    val bubbleColor = MaterialTheme.colorScheme.inverseSurface
    val onBubbleColor = MaterialTheme.colorScheme.inverseOnSurface
    val zones = flow.zones.map { zone ->
        val label = if (zone.low == zone.high) {
            debitRangeWord(zone.low)
        } else {
            stringResource(R.string.river_zone_label_range, debitRangeWord(zone.low), debitRangeWord(zone.high))
        }
        ZoneBand(zone, label.replaceFirstChar { it.titlecase(locale) }, dcFlowTextColor(zone.low), dcFlowTextColor(zone.high))
    }
    val scale = LogScale.of(points.map { it.flowM3s }, flow.zones)
    val end = LocalDate.now()
    val start = chartStart(points, end)
    val labelled = labelledDays(start, end)
    val dayFormat = DateTimeFormatter.ofPattern("d MMM", locale)
    val monthFormat = DateTimeFormatter.ofPattern("MMM", locale)
    val readoutFormat = DateTimeFormatter.ofPattern("EEE d MMM", locale)
    val description = stringResource(
        R.string.river_chart_description,
        dayFormat.format(points.first().date),
        formatFlow(points.minOf { it.flowM3s }, locale),
        formatFlow(points.maxOf { it.flowM3s }, locale),
    )
    val endLabel = stringResource(R.string.relative_short_today)
    var selectedDay by rememberSaveable(flow.stationName) { mutableStateOf<Long?>(null) }
    val selected = selectedDay?.let { day -> points.firstOrNull { it.date.toEpochDay() == day } }
    val readout = selected?.let { point ->
        val day = readoutFormat.format(point.date)
        val value = formatFlow(point.flowM3s, locale)
        when (val position = flow.zones.positionOf(point.flowM3s)) {
            is ZonePosition.Within -> stringResource(R.string.river_chart_reading_level, day, value, zoneLevelText(position.zone))
            else -> stringResource(R.string.river_chart_reading, day, value)
        }
    }

    val labelStyle = axisStyle.copy(fontWeight = FontWeight.SemiBold, lineHeight = 13.sp)
    val labels = zones.map { textMeasurer.measure(it.label, labelStyle.copy(color = it.highColor)) }
    val ticks = scale.ticks().map { it to textMeasurer.measure(formatTick(it, locale), axisStyle) }
    val dateHeight = textMeasurer.measure(endLabel, axisStyle).size.height
    val frame = ChartFrame(
        leftPx = (ticks.maxOfOrNull { it.second.size.width }?.plus(with(density) { 4.dp.toPx() }) ?: with(density) { 4.dp.toPx() }) +
            if (annotated) with(density) { ANNOTATION_INSET.toPx() } else 0f,
        rightPx = labels.maxOfOrNull { it.size.width + with(density) { 6.dp.toPx() } } ?: with(density) { 6.dp.toPx() },
        topPx = with(density) { 6.dp.toPx() },
        bottomPx = 2 * dateHeight + with(density) { (if (annotated) 12.dp + ANNOTATION_INSET else 12.dp).toPx() },
        dotPx = with(density) { 6.dp.toPx() },
        start = start,
        days = (end.toEpochDay() - start.toEpochDay()).coerceAtLeast(1),
    )
    val height = if (annotated) CHART_HEIGHT + ANNOTATION_INSET else CHART_HEIGHT
    val interactive = !annotated
    Canvas(
        modifier = modifier
            .height(height)
            .semantics { contentDescription = description }
            .then(
                if (interactive) {
                    Modifier.pointerInput(points) {
                        val geometry = frame.at(size.width.toFloat(), size.height.toFloat())
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val before = selectedDay
                            val picked = points[nearestPointIndex(points, geometry.dayAt(down.position.x), start)].date.toEpochDay()
                            selectedDay = picked
                            var dragged = false
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed || !change.pressed) break
                                val delta = change.position - down.position
                                if (!dragged && abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) dragged = true
                                if (dragged) {
                                    selectedDay =
                                        points[nearestPointIndex(points, geometry.dayAt(change.position.x), start)].date.toEpochDay()
                                    change.consume()
                                }
                            }
                            // A tap on the day already read puts the reading away.
                            if (!dragged && before == picked) selectedDay = null
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        val g = frame.at(size.width, size.height)
        fun y(value: Double) = g.bottom - scale.fraction(value) * (g.bottom - g.top)
        fun x(date: LocalDate) = g.x(date)

        zones.forEachIndexed { index, band ->
            val zoneBottom = y(band.zone.fromM3s)
            val zoneTop = band.zone.toM3s?.let(::y) ?: g.top
            val colors = listOf(band.highColor.copy(alpha = ZONE_ALPHA), band.lowColor.copy(alpha = ZONE_ALPHA))
            drawRect(
                brush = Brush.verticalGradient(colors, startY = zoneTop, endY = zoneBottom),
                topLeft = Offset(g.left, zoneTop),
                size = Size(g.right - g.left, (zoneBottom - zoneTop).coerceAtLeast(1f)),
            )
            // A thin line where one band gives way to the next.
            if (index >
                0
            ) {
                drawLine(
                    haloColor.copy(alpha = 0.8f),
                    Offset(g.left, zoneBottom),
                    Offset(g.right, zoneBottom),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
        // Centred on its band, pushed up when the one below leaves no room.
        var labelFloor = size.height
        zones.forEachIndexed { index, band ->
            val label = labels[index]
            val zoneBottom = y(band.zone.fromM3s)
            val zoneTop = band.zone.toM3s?.let(::y) ?: g.top
            val labelTop = minOf((zoneTop + zoneBottom - label.size.height) / 2, labelFloor - label.size.height).coerceAtLeast(0f)
            drawText(label, topLeft = Offset(g.right + 6.dp.toPx(), labelTop))
            labelFloor = labelTop
        }
        ticks.forEach { (value, text) ->
            drawLine(gridColor, Offset(g.left, y(value)), Offset(g.right, y(value)), strokeWidth = 1.dp.toPx())
            drawText(text, topLeft = Offset(g.left - 4.dp.toPx() - text.size.width, y(value) - text.size.height / 2))
        }
        // A tick every day, a figure and a line every second one; the month under the first of each.
        var day = start
        while (!day.isAfter(end)) {
            val isLabelled = day in labelled
            drawLine(
                gridColor,
                Offset(x(day), g.bottom),
                Offset(x(day), g.bottom + if (isLabelled) 5.dp.toPx() else 3.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
            if (isLabelled) {
                val isToday = day == end
                drawLine(
                    gridColor.copy(alpha = 0.7f),
                    Offset(x(day), g.top),
                    Offset(x(day), g.bottom),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = if (isToday) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null,
                )
                val figure = textMeasurer.measure(
                    if (isToday) endLabel else day.dayOfMonth.toString(),
                    if (isToday) axisStyle.copy(fontWeight = FontWeight.Bold, color = lineColor) else axisStyle,
                )
                drawText(figure, topLeft = Offset(x(day) - figure.size.width / 2, g.bottom + 6.dp.toPx()))
                if (day == labelled.first() || day.dayOfMonth <= 2) {
                    val month = textMeasurer.measure(monthFormat.format(day), axisStyle)
                    drawText(month, topLeft = Offset(x(day) - month.size.width / 2, g.bottom + 6.dp.toPx() + figure.size.height))
                }
            }
            day = day.plusDays(1)
        }
        // A day without a mean breaks the line.
        val path = Path()
        points.forEachIndexed { index, point ->
            val follows = index > 0 && point.date.toEpochDay() - points[index - 1].date.toEpochDay() <= 1
            if (follows) path.lineTo(x(point.date), y(point.flowM3s)) else path.moveTo(x(point.date), y(point.flowM3s))
        }
        drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val last = Offset(x(points.last().date), y(points.last().flowM3s))
        drawCircle(haloColor, radius = 6.dp.toPx(), center = last)
        drawCircle(lineColor, radius = 4.5.dp.toPx(), center = last)

        if (selected != null && readout != null) {
            val at = Offset(x(selected.date), y(selected.flowM3s))
            drawLine(lineColor, Offset(at.x, g.top), Offset(at.x, g.bottom), strokeWidth = 1.5.dp.toPx())
            drawCircle(haloColor, radius = 7.dp.toPx(), center = at)
            drawCircle(lineColor, radius = 5.dp.toPx(), center = at)
            drawCircle(haloColor, radius = 2.5.dp.toPx(), center = at)
            val text = textMeasurer.measure(readout, axisStyle.copy(color = onBubbleColor))
            val padding = 9.dp.toPx()
            val bubbleSize = Size(text.size.width + 2 * padding, text.size.height + 8.dp.toPx())
            // At the top, or at the bottom when the curve is up there.
            val bubbleTop = if (at.y - g.top >
                bubbleSize.height + 14.dp.toPx()
            ) {
                g.top + 2.dp.toPx()
            } else {
                g.bottom - bubbleSize.height - 2.dp.toPx()
            }
            val bubbleLeft = (at.x - bubbleSize.width / 2).coerceIn(0f, (size.width - bubbleSize.width).coerceAtLeast(0f))
            drawRoundRect(bubbleColor, Offset(bubbleLeft, bubbleTop), bubbleSize, CornerRadius(bubbleSize.height / 2))
            drawText(text, topLeft = Offset(bubbleLeft + padding, bubbleTop + 4.dp.toPx()))
        }

        if (annotated) {
            fun badge(number: Int, center: Offset) {
                drawCircle(badgeColor, radius = BADGE_RADIUS.toPx(), center = center)
                val text = textMeasurer.measure(number.toString(), axisStyle.copy(color = onBadgeColor, fontWeight = FontWeight.Bold))
                drawText(text, topLeft = Offset(center.x - text.size.width / 2, center.y - text.size.height / 2))
            }
            fun arrow(from: Offset, to: Offset) {
                val stroke = 1.5.dp.toPx()
                drawLine(badgeColor, from, to, strokeWidth = stroke)
                val direction = Offset(to.x - from.x, to.y - from.y).let { it / it.getDistance() }
                val side = Offset(-direction.y, direction.x)
                val tip = 5.dp.toPx()
                drawLine(badgeColor, to, to - direction * tip + side * tip, strokeWidth = stroke)
                drawLine(badgeColor, to, to - direction * tip - side * tip, strokeWidth = stroke)
            }
            val radius = BADGE_RADIUS.toPx()
            // 1: the days, an arrow under their figures.
            val timeY = size.height - radius - 1.dp.toPx()
            arrow(Offset(g.left, timeY), Offset(g.right - g.dot, timeY))
            badge(1, Offset((g.left + g.right) / 2, timeY))
            // 2: the flow, an arrow up the left side.
            val flowX = radius + 1.dp.toPx()
            arrow(Offset(flowX, g.bottom), Offset(flowX, g.top))
            badge(2, Offset(flowX, (g.top + g.bottom) / 2))
            // 4 (3 without bands): the latest measure, on the side of the dot the curve does not come from.
            val before = points.getOrNull(points.size - 2)?.let { Offset(x(it.date), y(it.flowM3s)) }
            val gap = 24.dp.toPx()
            val offsets = if (before != null && before.y <= last.y) listOf(gap, -gap) else listOf(-gap, gap)
            val fourth = offsets.map { Offset(last.x - 14.dp.toPx(), last.y + it) }
                .firstOrNull { it.y in (g.top + radius)..(g.bottom - radius) } ?: Offset(last.x - 14.dp.toPx(), last.y - gap)
            drawLine(badgeColor, fourth, last, strokeWidth = 1.5.dp.toPx())
            badge(if (zones.isEmpty()) 3 else 4, fourth)
            // 3: a band, the one whose middle is the farthest from the curve and from the 4.
            if (zones.isNotEmpty()) {
                val thirdX = g.right - 16.dp.toPx()
                val curveAtThird = curveY(points, thirdX, ::x, ::y) ?: last.y
                val third = zones.map { band ->
                    val zoneBottom = y(band.zone.fromM3s)
                    val zoneTop = band.zone.toM3s?.let(::y) ?: g.top
                    Offset(thirdX, (zoneTop + zoneBottom) / 2)
                }.maxBy {
                    minOf(abs(it.y - curveAtThird), (it - fourth).getDistance(), 3 * radius) * 1000 -
                        abs(it.y - (g.top + g.bottom) / 2)
                }
                badge(3, third)
            }
        }
    }
}

/** The horizontal and vertical room of the chart, apart from its drawing: what the touch also needs. */
private class ChartFrame(
    val leftPx: Float,
    /** The width kept at the right for the level names. */
    val rightPx: Float,
    val topPx: Float,
    /** The height kept under the plot for the dates (and the arrow of the explanation). */
    val bottomPx: Float,
    /** Room kept at the right of today's point. */
    val dotPx: Float,
    val start: LocalDate,
    val days: Long,
) {
    fun at(width: Float, height: Float) = ChartGeometry(leftPx, width - rightPx, topPx, height - bottomPx, dotPx, start, days)
}

private class ChartGeometry(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
    val dot: Float,
    private val start: LocalDate,
    private val days: Long,
) {
    fun x(date: LocalDate): Float = left + (right - left - dot) * (date.toEpochDay() - start.toEpochDay()) / days

    /** The day, counted from the start of the chart, at the horizontal position [x]. */
    fun dayAt(x: Float): Float = (x - left) / (right - left - dot) * days
}

/** Where the curve is at the horizontal position [atX], null outside it. */
private fun curveY(points: List<ChartPoint>, atX: Float, x: (LocalDate) -> Float, y: (Double) -> Float): Float? {
    for (index in 1 until points.size) {
        val from = points[index - 1]
        val to = points[index]
        val x0 = x(from.date)
        val x1 = x(to.date)
        if (atX in x0..x1 && x1 > x0) return y(from.flowM3s) + (y(to.flowM3s) - y(from.flowM3s)) * (atX - x0) / (x1 - x0)
    }
    return null
}

@Composable
private fun zoneLevelText(zone: FlowZone): String = if (zone.low == zone.high) {
    debitRangeWord(zone.low)
} else {
    stringResource(R.string.prediction_range, debitRangeWord(zone.low), debitRangeWord(zone.high))
}

private class ZoneBand(val zone: FlowZone, val label: String, val lowColor: Color, val highColor: Color)

/** Whether there is a curve to draw: several days, or one with the bands to place it in. */
internal fun MeasuredRiverFlow.hasChart(): Boolean {
    val points = curvePoints()
    return points.isNotEmpty() && (zones.isNotEmpty() || points.size >= 2)
}

/** The first day of the chart: 14 days ending [end], earlier when the curve starts before. */
internal fun chartStart(points: List<ChartPoint>, end: LocalDate): LocalDate = minOf(points.first().date, end.minusDays(MIN_CHART_DAYS))

/** The days written under the chart, oldest first: [end] and every second day before it. */
internal fun labelledDays(start: LocalDate, end: LocalDate): List<LocalDate> =
    generateSequence(end) { it.minusDays(2) }.takeWhile { !it.isBefore(start) }.toList().reversed()

/** The point nearest to [dayOffset] days after [start]: the one a finger on the chart reads. */
internal fun nearestPointIndex(points: List<ChartPoint>, dayOffset: Float, start: LocalDate): Int =
    points.indices.minBy { abs(points[it].date.toEpochDay() - start.toEpochDay() - dayOffset) }

/** The daily means, then the latest measure of today. */
internal fun MeasuredRiverFlow.curvePoints(zone: ZoneId = ZoneId.systemDefault()): List<ChartPoint> {
    val days = history.map { ChartPoint(it.date, it.flowM3s) }
    val latest = flowM3s ?: return days
    val date = measuredAt?.atZone(zone)?.toLocalDate() ?: return days
    return days.filter { it.date < date } + ChartPoint(date, latest)
}

internal data class ChartPoint(val date: LocalDate, val flowM3s: Double)

/** Decimal logarithms of the flows from the bottom to the top of the chart. */
internal data class LogScale(val low: Double, val high: Double) {
    /** 0 at the bottom, 1 at the top, held within them. */
    fun fraction(flowM3s: Double): Float = ((log(flowM3s) - low) / (high - low)).toFloat().coerceIn(0f, 1f)

    /** Powers of ten inside the scale, with the 2 and 5 between them when it spans little. */
    fun ticks(): List<Double> {
        val steps = if (high - low < 1.5) listOf(1.0, 2.0, 5.0) else listOf(1.0)
        return (-3..5).flatMap { power -> steps.map { it * Math.pow(10.0, power.toDouble()) } }
            .filter { Math.log10(it) in low..high }
    }

    companion object {
        private const val MIN_FLOW_M3S = 0.001
        private const val MARGIN = 0.12
        private const val MIN_SPAN = 0.8

        private fun log(flowM3s: Double) = Math.log10(flowM3s.coerceAtLeast(MIN_FLOW_M3S))

        /** Holds the curve and every zone bound, with room for a zone that has none above or below. */
        fun of(flows: List<Double>, zones: List<FlowZone>): LogScale {
            val bounds = zones.flatMap { listOfNotNull(it.fromM3s.takeIf { from -> from > 0.0 }, it.toM3s) }
            // A dry river sits at the bottom: it would otherwise stretch the scale down to nothing.
            val values = (flows.filter { it > MIN_FLOW_M3S } + bounds).ifEmpty { listOf(MIN_FLOW_M3S) }.map(::log)
            var low = values.min() - MARGIN
            var high = values.max() + MARGIN
            if (zones.firstOrNull()?.fromM3s == 0.0) low = minOf(low, log(zones.first().toM3s ?: MIN_FLOW_M3S) - 3 * MARGIN)
            if (zones.isNotEmpty() && zones.last().toM3s == null) high = maxOf(high, log(zones.last().fromM3s) + 3 * MARGIN)
            val missing = MIN_SPAN - (high - low)
            if (missing > 0) {
                low -= missing / 2
                high += missing / 2
            }
            return LogScale(low, high)
        }
    }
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

/** "0,01", "1", "100": a round value of the axis. */
private fun formatTick(m3s: Double, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }.format(m3s)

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

private val CHART_HEIGHT = 196.dp

/** The room the numbered arrows of the explanation take, at the left and under the dates. */
private val ANNOTATION_INSET = 24.dp
private val BADGE_RADIUS = 9.dp
private const val ZONE_ALPHA = 0.24f
private const val MIN_CHART_DAYS = 13L

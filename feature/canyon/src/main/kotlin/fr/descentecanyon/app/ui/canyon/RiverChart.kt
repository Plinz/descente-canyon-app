package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.FlowZone
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.model.ZonePosition
import fr.descentecanyon.app.domain.model.positionOf
import fr.descentecanyon.app.ui.common.localizedDateFormatter
import fr.descentecanyon.app.ui.components.debitRangeWord
import fr.descentecanyon.app.ui.design.dcFlowTextColor
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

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
    val plot = chartPlot(flow, points, annotated)
    var selectedDay by rememberSaveable(flow.stationName) { mutableStateOf<Long?>(null) }
    val selected = selectedDay?.let { day -> points.firstOrNull { it.date.toEpochDay() == day } }
    val readout = selected?.let { chartReadout(flow, it, plot.locale) }
    val description = stringResource(
        R.string.river_chart_description,
        plot.dayFormat.format(points.first().date),
        formatFlow(points.minOf { it.flowM3s }, plot.locale),
        formatFlow(points.maxOf { it.flowM3s }, plot.locale),
    )
    Canvas(
        modifier = modifier
            .height(if (annotated) CHART_HEIGHT + ANNOTATION_INSET else CHART_HEIGHT)
            .semantics { contentDescription = description }
            .then(
                if (annotated) {
                    Modifier
                } else {
                    Modifier.chartTouch(points, plot.frame, plot.start, readSelected = { selectedDay }, onSelect = { selectedDay = it })
                },
            ),
    ) {
        val g = plot.frame.at(size.width, size.height)
        drawZoneBands(plot, g)
        drawZoneLabels(plot, g)
        drawValueAxis(plot, g)
        drawDayAxis(plot, g)
        drawCurve(plot, g)
        if (selected != null && readout != null) drawReadout(plot, g, selected, readout)
        if (annotated) drawAnnotations(plot, g)
    }
}

@Composable
private fun chartReadout(flow: MeasuredRiverFlow, point: ChartPoint, locale: Locale): String {
    val day = localizedDateFormatter(locale, "EEEdMMM").format(point.date)
    val value = formatFlow(point.flowM3s, locale)
    return when (val position = flow.zones.positionOf(point.flowM3s)) {
        is ZonePosition.Within -> stringResource(R.string.river_chart_reading_level, day, value, zoneLevelText(position.zone))
        else -> stringResource(R.string.river_chart_reading, day, value)
    }
}

@Composable
private fun zoneLevelText(zone: FlowZone): String = if (zone.low == zone.high) {
    debitRangeWord(zone.low)
} else {
    stringResource(R.string.prediction_range, debitRangeWord(zone.low), debitRangeWord(zone.high))
}

/** A touch or a drag on the chart reads the day under the finger; a tap on the day already read puts the reading away. */
private fun Modifier.chartTouch(
    points: List<ChartPoint>,
    frame: ChartFrame,
    start: LocalDate,
    readSelected: () -> Long?,
    onSelect: (Long?) -> Unit,
): Modifier = pointerInput(points) {
    val geometry = frame.at(size.width.toFloat(), size.height.toFloat())
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val before = readSelected()
        val picked = points[nearestPointIndex(points, geometry.dayAt(down.position.x), start)].date.toEpochDay()
        onSelect(picked)
        var dragged = false
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (change.isConsumed || !change.pressed) break
            val delta = change.position - down.position
            if (!dragged && abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) dragged = true
            if (dragged) {
                onSelect(points[nearestPointIndex(points, geometry.dayAt(change.position.x), start)].date.toEpochDay())
                change.consume()
            }
        }
        // A tap on the day already read puts the reading away.
        if (!dragged && before == picked) onSelect(null)
    }
}

/** What the drawing of the chart needs, measured once: the bands, the texts, the colours, the frame. */
private class ChartPlot(
    val locale: Locale,
    val points: List<ChartPoint>,
    val zones: List<ZoneBand>,
    val labels: List<TextLayoutResult>,
    val ticks: List<Pair<Double, TextLayoutResult>>,
    val scale: LogScale,
    val start: LocalDate,
    val end: LocalDate,
    val labelled: List<LocalDate>,
    val frame: ChartFrame,
    val dayFormat: DateTimeFormatter,
    val monthFormat: DateTimeFormatter,
    val endLabel: String,
    val textMeasurer: TextMeasurer,
    val axisStyle: TextStyle,
    val gridColor: Color,
    val lineColor: Color,
    val haloColor: Color,
    val badgeColor: Color,
    val onBadgeColor: Color,
    val bubbleColor: Color,
    val onBubbleColor: Color,
) {
    fun y(g: ChartGeometry, value: Double): Float = g.bottom - scale.fraction(value) * (g.bottom - g.top)

    /** The bottom and the top of a band, the open end of the highest one reaching the top of the plot. */
    fun bandSpan(g: ChartGeometry, band: ZoneBand): Pair<Float, Float> =
        y(g, band.zone.fromM3s) to (band.zone.toM3s?.let { y(g, it) } ?: g.top)
}

@Composable
private fun chartPlot(flow: MeasuredRiverFlow, points: List<ChartPoint>, annotated: Boolean): ChartPlot {
    val locale = LocalLocale.current.platformLocale
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val endLabel = stringResource(R.string.relative_short_today)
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
    return ChartPlot(
        locale = locale,
        points = points,
        zones = zones,
        labels = labels,
        ticks = ticks,
        scale = scale,
        start = start,
        end = end,
        labelled = labelledDays(start, end),
        frame = frame,
        dayFormat = localizedDateFormatter(locale, "dMMM"),
        monthFormat = localizedDateFormatter(locale, "MMM"),
        endLabel = endLabel,
        textMeasurer = textMeasurer,
        axisStyle = axisStyle,
        gridColor = MaterialTheme.colorScheme.outlineVariant,
        lineColor = MaterialTheme.colorScheme.onSurface,
        haloColor = MaterialTheme.colorScheme.surfaceVariant,
        badgeColor = MaterialTheme.colorScheme.primary,
        onBadgeColor = MaterialTheme.colorScheme.onPrimary,
        bubbleColor = MaterialTheme.colorScheme.inverseSurface,
        onBubbleColor = MaterialTheme.colorScheme.inverseOnSurface,
    )
}

/** A gradient band per zone, a thin line where one band gives way to the next. */
private fun DrawScope.drawZoneBands(plot: ChartPlot, g: ChartGeometry) {
    plot.zones.forEachIndexed { index, band ->
        val (zoneBottom, zoneTop) = plot.bandSpan(g, band)
        val colors = listOf(band.highColor.copy(alpha = ZONE_ALPHA), band.lowColor.copy(alpha = ZONE_ALPHA))
        drawRect(
            brush = Brush.verticalGradient(colors, startY = zoneTop, endY = zoneBottom),
            topLeft = Offset(g.left, zoneTop),
            size = Size(g.right - g.left, (zoneBottom - zoneTop).coerceAtLeast(1f)),
        )
        if (index > 0) {
            drawLine(
                plot.haloColor.copy(alpha = 0.8f),
                Offset(g.left, zoneBottom),
                Offset(g.right, zoneBottom),
                strokeWidth = 1.dp.toPx(),
            )
        }
    }
}

/** The name of each level at the right: centred on its band, pushed up when the one below leaves no room. */
private fun DrawScope.drawZoneLabels(plot: ChartPlot, g: ChartGeometry) {
    var labelFloor = size.height
    plot.zones.forEachIndexed { index, band ->
        val label = plot.labels[index]
        val (zoneBottom, zoneTop) = plot.bandSpan(g, band)
        val labelTop = minOf((zoneTop + zoneBottom - label.size.height) / 2, labelFloor - label.size.height).coerceAtLeast(0f)
        drawText(label, topLeft = Offset(g.right + 6.dp.toPx(), labelTop))
        labelFloor = labelTop
    }
}

/** The flows at the left, each with its line across the plot. */
private fun DrawScope.drawValueAxis(plot: ChartPlot, g: ChartGeometry) {
    plot.ticks.forEach { (value, text) ->
        val y = plot.y(g, value)
        drawLine(plot.gridColor, Offset(g.left, y), Offset(g.right, y), strokeWidth = 1.dp.toPx())
        drawText(text, topLeft = Offset(g.left - 4.dp.toPx() - text.size.width, y - text.size.height / 2))
    }
}

/** A tick every day, a figure and a line every second one; the month under the first of each. */
private fun DrawScope.drawDayAxis(plot: ChartPlot, g: ChartGeometry) {
    var day = plot.start
    while (!day.isAfter(plot.end)) {
        val x = g.x(day)
        val isLabelled = day in plot.labelled
        drawLine(
            plot.gridColor,
            Offset(x, g.bottom),
            Offset(x, g.bottom + if (isLabelled) 5.dp.toPx() else 3.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
        )
        if (isLabelled) {
            val isToday = day == plot.end
            drawLine(
                plot.gridColor.copy(alpha = 0.7f),
                Offset(x, g.top),
                Offset(x, g.bottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = if (isToday) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null,
            )
            val figure = plot.textMeasurer.measure(
                if (isToday) plot.endLabel else day.dayOfMonth.toString(),
                if (isToday) plot.axisStyle.copy(fontWeight = FontWeight.Bold, color = plot.lineColor) else plot.axisStyle,
            )
            drawText(figure, topLeft = Offset(x - figure.size.width / 2, g.bottom + 6.dp.toPx()))
            if (day == plot.labelled.first() || day.dayOfMonth <= 2) {
                val month = plot.textMeasurer.measure(plot.monthFormat.format(day), plot.axisStyle)
                drawText(month, topLeft = Offset(x - month.size.width / 2, g.bottom + 6.dp.toPx() + figure.size.height))
            }
        }
        day = day.plusDays(1)
    }
}

/** The line of the daily means (a day without a mean breaks it), and today's dot. */
private fun DrawScope.drawCurve(plot: ChartPlot, g: ChartGeometry) {
    val points = plot.points
    val path = Path()
    points.forEachIndexed { index, point ->
        val follows = index > 0 && point.date.toEpochDay() - points[index - 1].date.toEpochDay() <= 1
        if (follows) path.lineTo(g.x(point.date), plot.y(g, point.flowM3s)) else path.moveTo(g.x(point.date), plot.y(g, point.flowM3s))
    }
    drawPath(path, plot.lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    val last = Offset(g.x(points.last().date), plot.y(g, points.last().flowM3s))
    drawCircle(plot.haloColor, radius = 6.dp.toPx(), center = last)
    drawCircle(plot.lineColor, radius = 4.5.dp.toPx(), center = last)
}

/** The day read by touch: a line, a dot on the curve and a bubble with the flow, at the top or at the bottom when the curve is up there. */
private fun DrawScope.drawReadout(plot: ChartPlot, g: ChartGeometry, selected: ChartPoint, readout: String) {
    val at = Offset(g.x(selected.date), plot.y(g, selected.flowM3s))
    drawLine(plot.lineColor, Offset(at.x, g.top), Offset(at.x, g.bottom), strokeWidth = 1.5.dp.toPx())
    drawCircle(plot.haloColor, radius = 7.dp.toPx(), center = at)
    drawCircle(plot.lineColor, radius = 5.dp.toPx(), center = at)
    drawCircle(plot.haloColor, radius = 2.5.dp.toPx(), center = at)
    val text = plot.textMeasurer.measure(readout, plot.axisStyle.copy(color = plot.onBubbleColor))
    val padding = 9.dp.toPx()
    val bubbleSize = Size(text.size.width + 2 * padding, text.size.height + 8.dp.toPx())
    val bubbleTop = if (at.y - g.top > bubbleSize.height + 14.dp.toPx()) {
        g.top + 2.dp.toPx()
    } else {
        g.bottom - bubbleSize.height - 2.dp.toPx()
    }
    val bubbleLeft = (at.x - bubbleSize.width / 2).coerceIn(0f, (size.width - bubbleSize.width).coerceAtLeast(0f))
    drawRoundRect(plot.bubbleColor, Offset(bubbleLeft, bubbleTop), bubbleSize, CornerRadius(bubbleSize.height / 2))
    drawText(text, topLeft = Offset(bubbleLeft + padding, bubbleTop + 4.dp.toPx()))
}

/** The numbers and arrows of the explanation screen: the days, the flow, a band, the latest measure. */
private fun DrawScope.drawAnnotations(plot: ChartPlot, g: ChartGeometry) {
    val points = plot.points
    fun x(date: LocalDate) = g.x(date)

    fun y(value: Double) = plot.y(g, value)

    fun badge(number: Int, center: Offset) {
        drawCircle(plot.badgeColor, radius = BADGE_RADIUS.toPx(), center = center)
        val text = plot.textMeasurer.measure(
            number.toString(),
            plot.axisStyle.copy(color = plot.onBadgeColor, fontWeight = FontWeight.Bold),
        )
        drawText(text, topLeft = Offset(center.x - text.size.width / 2, center.y - text.size.height / 2))
    }

    fun arrow(from: Offset, to: Offset) {
        val stroke = 1.5.dp.toPx()
        drawLine(plot.badgeColor, from, to, strokeWidth = stroke)
        val direction = Offset(to.x - from.x, to.y - from.y).let { it / it.getDistance() }
        val side = Offset(-direction.y, direction.x)
        val tip = 5.dp.toPx()
        drawLine(plot.badgeColor, to, to - direction * tip + side * tip, strokeWidth = stroke)
        drawLine(plot.badgeColor, to, to - direction * tip - side * tip, strokeWidth = stroke)
    }

    val last = Offset(x(points.last().date), y(points.last().flowM3s))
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
    drawLine(plot.badgeColor, fourth, last, strokeWidth = 1.5.dp.toPx())
    badge(if (plot.zones.isEmpty()) 3 else 4, fourth)
    // 3: a band, the one whose middle is the farthest from the curve and from the 4.
    if (plot.zones.isNotEmpty()) {
        val thirdX = g.right - 16.dp.toPx()
        val curveAtThird = curveY(points, thirdX, ::x, ::y) ?: last.y
        val third = plot.zones.map { band ->
            val (zoneBottom, zoneTop) = plot.bandSpan(g, band)
            Offset(thirdX, (zoneTop + zoneBottom) / 2)
        }.maxBy {
            minOf(abs(it.y - curveAtThird), (it - fourth).getDistance(), 3 * radius) * 1000 -
                abs(it.y - (g.top + g.bottom) / 2)
        }
        badge(3, third)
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

private class ZoneBand(val zone: FlowZone, val label: String, val lowColor: Color, val highColor: Color)

/** "0,01", "1", "100": a round value of the axis. */
private fun formatTick(m3s: Double, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }.format(m3s)

private val CHART_HEIGHT = 196.dp

/** The room the numbered arrows of the explanation take, at the left and under the dates. */
private val ANNOTATION_INSET = 24.dp
private val BADGE_RADIUS = 9.dp
private const val ZONE_ALPHA = 0.24f

package fr.descentecanyon.app.ui.canyon

import fr.descentecanyon.app.domain.model.FlowZone
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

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

internal const val MIN_CHART_DAYS = 13L

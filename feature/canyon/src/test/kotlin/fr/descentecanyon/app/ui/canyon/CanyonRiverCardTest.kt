package fr.descentecanyon.app.ui.canyon

import fr.descentecanyon.app.domain.model.DailyFlow
import fr.descentecanyon.app.domain.model.FlowZone
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.model.NiveauDebit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CanyonRiverCardTest {

    private val flow = MeasuredRiverFlow(
        stationName = "Gauge",
        river = null,
        isUpstream = false,
        kmDownstream = null,
        flowM3s = 2.0,
        measuredAt = Instant.parse("2026-11-25T09:30:00Z"),
        flow24hBeforeM3s = null,
        yesterdayMeanM3s = 3.0,
        history = listOf(DailyFlow(LocalDate.parse("2026-11-24"), 3.0), DailyFlow(LocalDate.parse("2026-11-25"), 2.5)),
    )

    @Test
    fun `the latest measure ends the curve in place of the mean of its day`() {
        assertEquals(
            listOf(ChartPoint(LocalDate.parse("2026-11-24"), 3.0), ChartPoint(LocalDate.parse("2026-11-25"), 2.0)),
            flow.curvePoints(ZoneOffset.UTC),
        )
        assertEquals(2, flow.copy(flowM3s = null, measuredAt = null).curvePoints(ZoneOffset.UTC).size)
    }

    @Test
    fun `the log scale holds the curve, the zone bounds and room for the open zones`() {
        val zones = listOf(
            FlowZone(NiveauDebit.SEC, NiveauDebit.SEC, 0.0, 0.1),
            FlowZone(NiveauDebit.CORRECT, NiveauDebit.CRUE, 0.1, null),
        )
        val scale = LogScale.of(listOf(0.0, 0.05), zones)

        assertTrue(scale.fraction(0.1) in 0.1f..0.9f)
        assertEquals(0f, scale.fraction(0.0), 1e-6f)
        assertTrue(scale.ticks().contains(0.1))
    }

    @Test
    fun `a steady flow still gets a scale with ticks`() {
        val scale = LogScale.of(listOf(3.0, 3.0), emptyList())

        assertEquals(0.5f, scale.fraction(3.0), 1e-4f)
        assertEquals(listOf(2.0, 5.0), scale.ticks())
    }

    @Test
    fun `a figure is written under every second day, today at the end`() {
        val today = LocalDate.parse("2026-12-09")
        val days = labelledDays(today.minusDays(13), today)

        assertEquals(
            listOf("2026-11-27", "2026-11-29", "2026-12-01", "2026-12-03", "2026-12-05", "2026-12-07", "2026-12-09").map(LocalDate::parse),
            days,
        )
        // A curve that starts earlier widens the chart: its figures still count back from today.
        assertEquals(LocalDate.parse("2026-12-09"), labelledDays(today.minusDays(20), today).last())
        assertEquals(LocalDate.parse("2026-11-19"), labelledDays(today.minusDays(20), today).first())
    }

    @Test
    fun `the chart shows the last 14 days, more when the curve starts before`() {
        val today = LocalDate.parse("2026-12-09")

        assertEquals(today.minusDays(13), chartStart(listOf(ChartPoint(today.minusDays(3), 1.0)), today))
        assertEquals(today.minusDays(20), chartStart(listOf(ChartPoint(today.minusDays(20), 1.0)), today))
    }

    @Test
    fun `a finger reads the point nearest to it`() {
        val start = LocalDate.parse("2026-11-26")
        val points = listOf(
            ChartPoint(start, 7.0),
            ChartPoint(start.plusDays(1), 3.0),
            ChartPoint(start.plusDays(3), 2.0),
        )

        assertEquals(0, nearestPointIndex(points, -2f, start))
        assertEquals(1, nearestPointIndex(points, 1.2f, start))
        // The day without a mean is not there to read: the nearer neighbour answers.
        assertEquals(2, nearestPointIndex(points, 2.1f, start))
        assertEquals(1, nearestPointIndex(points, 1.9f, start))
        assertEquals(2, nearestPointIndex(points, 30f, start))
    }

    @Test
    fun `a chart needs several days, or bands to place a single one in`() {
        val zones = listOf(FlowZone(NiveauDebit.SEC, NiveauDebit.CORRECT, 0.0, 1.0))
        val single = flow.copy(history = emptyList(), flowM3s = null, measuredAt = null)

        val severalDays = flow.copy(history = listOf("2026-11-20", "2026-11-21", "2026-11-22").map { DailyFlow(LocalDate.parse(it), 1.0) })
        assertTrue(severalDays.hasChart())
        assertTrue(!single.hasChart())
        assertTrue(single.copy(history = listOf(DailyFlow(LocalDate.parse("2026-11-25"), 1.0)), zones = zones).hasChart())
        assertTrue(!single.copy(history = listOf(DailyFlow(LocalDate.parse("2026-11-25"), 1.0))).hasChart())
    }
}

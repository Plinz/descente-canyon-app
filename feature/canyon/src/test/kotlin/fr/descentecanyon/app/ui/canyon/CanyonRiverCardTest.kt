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
}

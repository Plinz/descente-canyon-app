package fr.descentecanyon.app.domain.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdfReservoirTrendTest {

    private val start = Instant.parse("2026-06-10T00:00:00Z")

    private fun hourly(vararg levels: Double) = levels.mapIndexed { hour, level ->
        EdfPracticabilitySample(level, start.plusSeconds(hour * 3600L), EdfPracticabilityCondition.APPROPRIATE)
    }

    @Test
    fun `a rising reservoir gives the margin, the change of the last 6 hours and when the red threshold would be reached`() {
        // +0.10 m per hour, 0.60 m below the threshold at 08:00.
        val trend = EdfReservoirTrend.of(hourly(1208.0, 1208.1, 1208.2, 1208.3, 1208.4, 1208.5, 1208.6, 1208.7, 1208.8), 1209.4)

        assertNotNull(trend)
        trend!!
        assertEquals(0.6, trend.marginMeters, 1e-6)
        assertEquals(0.6, trend.changeMeters, 1e-6)
        assertEquals(6.0, trend.changeHours, 1e-6)
        assertTrue(trend.isRising)
        assertEquals(Instant.parse("2026-06-10T14:00:00Z"), trend.redReachedAt)
    }

    @Test
    fun `no projection beyond 12 hours, while falling or already above the threshold`() {
        val slow = EdfReservoirTrend.of(hourly(1200.0, 1200.0, 1200.0, 1200.1, 1200.2, 1200.3, 1200.4), 1209.15)
        assertNull(slow!!.redReachedAt)

        val falling = EdfReservoirTrend.of(hourly(1209.0, 1208.9, 1208.8, 1208.7, 1208.6, 1208.5, 1208.4), 1209.15)
        assertTrue(falling!!.isFalling)
        assertNull(falling.redReachedAt)

        val above = EdfReservoirTrend.of(hourly(1209.2, 1209.3, 1209.4, 1209.5, 1209.6, 1209.7, 1209.8), 1209.15)
        assertTrue(above!!.marginMeters < 0)
        assertNull(above.redReachedAt)
    }

    @Test
    fun `a steady level, a single sample or no threshold`() {
        val steady = EdfReservoirTrend.of(hourly(1204.0, 1204.01, 1204.0, 1204.02, 1204.0, 1204.01, 1204.02), 1209.15)
        assertFalse(steady!!.isRising)
        assertFalse(steady.isFalling)

        assertNull(EdfReservoirTrend.of(hourly(1204.0), 1209.15))
        assertNull(EdfReservoirTrend.of(hourly(1204.0, 1205.0), null))
    }
}

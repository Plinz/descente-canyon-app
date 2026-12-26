package fr.descentecanyon.app.outing

import fr.descentecanyon.app.domain.model.PlannedOuting
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutingVigilanceTimesTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 8, 14)

    private fun at(time: LocalDateTime): Instant = time.atZone(zone).toInstant()

    private val outing = PlannedOuting(
        canyonId = 2146,
        canyonName = "Vogealle",
        start = at(day.atTime(9, 0)),
        expectedBack = at(day.atTime(16, 0)),
        alertAt = at(day.atTime(19, 0)),
        departure = at(day.atTime(7, 0)),
    )

    @Test
    fun `the vigilance is read two hours before leaving, on leaving and at the start of the walk`() {
        assertEquals(
            listOf(day.atTime(5, 0), day.atTime(7, 0), day.atTime(9, 0)).map(::at),
            vigilanceCheckTimes(outing).values.sorted(),
        )
        // Without a drive, leaving is the start.
        assertEquals(
            listOf(day.atTime(7, 0), day.atTime(9, 0)).map(::at),
            vigilanceCheckTimes(outing.copy(departure = null)).values.sorted(),
        )
    }

    @Test
    fun `the night is quiet, except shortly before leaving`() {
        fun canTell(time: LocalDateTime) = OutingQuietHours.canTell(outing, time.atZone(zone))
        assertTrue(canTell(day.minusDays(1).atTime(21, 59)))
        assertFalse(canTell(day.minusDays(1).atTime(22, 0)))
        assertFalse(canTell(day.atTime(3, 59)))
        assertTrue(canTell(day.atTime(5, 0)))
    }
}

package fr.descentecanyon.app.domain.model

import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanyonVigilanceTest {

    /** In Paris, in August 2026. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Instant =
        LocalDateTime.of(2026, 8, day, hour, minute).atZone(CanyonVigilance.ZONE).toInstant()

    private val storm = warning(VigilanceLevel.YELLOW, at(14, 13), at(14, 20))

    private fun warning(level: VigilanceLevel, from: Instant, until: Instant) =
        VigilanceWarning(VigilancePhenomenon.STORM, level, "Haute-Savoie", from, until)

    private fun vigilance(vararg warnings: VigilanceWarning, issuedAt: Instant = at(14, 6)) = CanyonVigilance(
        listOf(VigilanceDepartment("Haute-Savoie", "https://vigilance.meteofrance.fr/fr/haute-savoie")),
        VigilanceBulletin(issuedAt, from = issuedAt, until = at(16, 0), warnings = warnings.toList()),
    )

    private fun warned(status: VigilanceStatus?): VigilanceStatus.Warned = status as VigilanceStatus.Warned

    @Test
    fun `a bulletin is current until the next one should have come`() {
        val morning = vigilance().bulletin!!
        assertTrue(morning.isCurrent(at(14, 15, 59)))
        // The 16:00 one may come late.
        assertTrue(morning.isCurrent(at(14, 16, 59)))
        assertFalse(morning.isCurrent(at(14, 17, 1)))

        val evening = vigilance(issuedAt = at(14, 15, 50)).bulletin!!
        assertTrue(evening.isCurrent(at(15, 6, 30)))
        assertFalse(evening.isCurrent(at(15, 7, 1)))
    }

    @Test
    fun `today's warning first, then tomorrow's, never a past one`() {
        val tomorrow = warning(VigilanceLevel.ORANGE, at(15, 14), at(15, 22))
        val vigilance = vigilance(storm, tomorrow, issuedAt = at(14, 16))

        assertEquals(listOf(storm), warned(vigilance.statusAt(at(14, 16, 30))).warnings)
        assertEquals(tomorrow, warned(vigilance.statusAt(at(14, 20))).worst)
    }

    @Test
    fun `the worst colour comes first`() {
        val orange = warning(VigilanceLevel.ORANGE, at(14, 17), at(14, 19))
        assertEquals(orange, warned(vigilance(storm, orange).statusAt(at(14, 9))).worst)
    }

    @Test
    fun `an old bulletin never says green, but its warning still running stays`() {
        val now = at(14, 18)
        assertEquals(VigilanceStatus.Outdated, vigilance().statusAt(now))
        assertEquals(VigilanceStatus.Outdated, vigilance().statusDuring(at(14, 18), at(14, 21), now))

        val warned = warned(vigilance(storm).statusAt(now))
        assertFalse(warned.isCurrent)
        assertEquals(VigilanceStatus.Outdated, vigilance(storm).statusAt(at(14, 20)))
    }

    @Test
    fun `an outing is judged on its own hours`() {
        val now = at(14, 8)
        val vigilance = vigilance(storm)
        warned(vigilance.statusDuring(at(14, 9), at(14, 13, 1), now))
        // Back just when it starts: outside.
        assertEquals(VigilanceStatus.Green, vigilance.statusDuring(at(14, 9), at(14, 13), now))
        assertEquals(VigilanceStatus.NotYet, vigilance.statusDuring(at(15, 9), at(16, 2), now))
    }

    @Test
    fun `overseas has no colour`() {
        val overseas = CanyonVigilance(listOf(VigilanceDepartment("La Réunion", "https://meteofrance.re/fr/vigilance")), bulletin = null)
        assertNull(overseas.statusAt(at(14, 9)))
        assertNull(overseas.statusDuring(at(14, 9), at(14, 12), at(14, 8)))
    }
}

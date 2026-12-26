package fr.descentecanyon.app.ui

import android.app.Application
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.VigilanceLevel
import fr.descentecanyon.app.domain.model.VigilancePhenomenon
import fr.descentecanyon.app.domain.model.VigilanceWarning
import fr.descentecanyon.app.ui.components.vigilanceHours
import fr.descentecanyon.app.ui.components.vigilanceIssuedAt
import fr.descentecanyon.app.ui.components.vigilanceLabel
import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "fr-rFR")
class VigilanceTextTest {

    private val resources: Resources = ApplicationProvider.getApplicationContext<Application>().resources
    private val morning = at(14, 8)

    /** In Paris, in August 2026. */
    private fun at(day: Int, hour: Int): Instant = LocalDateTime.of(2026, 8, day, hour, 0).atZone(CanyonVigilance.ZONE).toInstant()

    private fun hours(from: Instant, until: Instant, now: Instant = morning) =
        vigilanceHours(resources, VigilanceWarning(VigilancePhenomenon.STORM, VigilanceLevel.YELLOW, "Haute-Savoie", from, until), now)

    @Test
    fun `the hours are said from now`() {
        assertEquals("de 13:00 à 20:00", hours(at(14, 13), at(14, 20)))
        assertEquals("jusqu'à 20:00", hours(at(14, 6), at(14, 20)))
        assertEquals("de 13:00 à minuit", hours(at(14, 13), at(15, 0)))
        assertEquals("de 13:00 à 02:00 le lendemain", hours(at(14, 13), at(15, 2)))
        assertEquals("demain de 14:00 à minuit", hours(at(15, 14), at(16, 0)))
        // Started the day before, still running.
        assertEquals("jusqu'à 03:00", hours(at(13, 20), at(14, 9).minusSeconds(6 * 3600), now = at(14, 1)))
    }

    @Test
    fun `the bulletin always has its time, with its day when it is not today's`() {
        assertEquals("06:00", vigilanceIssuedAt(resources, at(14, 6), morning))
        assertEquals("hier 16:00", vigilanceIssuedAt(resources, at(13, 16), morning))
        assertEquals("12/08/2026 16:00", vigilanceIssuedAt(resources, at(12, 16), morning))
    }

    @Test
    fun `the colour and what it warns of`() {
        val flood = VigilanceWarning(VigilancePhenomenon.FLOOD, VigilanceLevel.RED, "Gard", morning, at(14, 20))
        assertEquals("Vigilance rouge crues", vigilanceLabel(resources, flood))
    }
}

package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.timeZone
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutingTimingTest {

    private val home = Place("Maison", 45.2, 5.7, lastUsedAt = 10, id = 1)
    private val camping = Place("Camping", 44.0, 6.8, id = 7)
    private val stay = Stay(7, LocalDate.of(2026, 7, 16), LocalDate.of(2026, 7, 20), id = 3)

    @Test
    fun `default time is the next quarter hour in the morning, else tomorrow at nine`() {
        assertEquals(OutingChoices(DAY, LocalTime.of(8, 15)), defaultChoices(DAY.atTime(8, 5)))
        assertEquals(OutingChoices(DAY, LocalTime.of(8, 15)), defaultChoices(DAY.atTime(8, 15, 40)))
        assertEquals(OutingChoices(DAY, LocalTime.of(13, 0)), defaultChoices(DAY.atTime(12, 59)))
        assertEquals(OutingChoices(DAY.plusDays(1), LocalTime.of(9, 0)), defaultChoices(DAY.atTime(13, 0)))
    }

    @Test
    fun `an earlier start is at a quarter hour, never later than the time set nor before six`() {
        val nine = LocalTime.of(9, 0)
        assertEquals(LocalTime.of(7, 45), earlierStart(LocalTime.of(7, 59, 30), nine))
        assertEquals(LocalTime.of(6, 0), earlierStart(LocalTime.of(6, 10), nine))
        assertNull(earlierStart(LocalTime.of(5, 55), nine))
        assertNull(earlierStart(LocalTime.of(9, 10), nine))
    }

    @Test
    fun `a new outing takes the settings, and nine o'clock on another day than the default one`() {
        val choices = newChoices(requestedDate = DAY.plusDays(3), places = listOf(home))

        assertEquals(DAY.plusDays(3), choices.date)
        assertEquals(LocalTime.of(9, 0), choices.anchorTime)
        assertEquals(5, choices.groupSize)
        assertEquals(GroupLevel.WITH_BEGINNERS, choices.groupLevel)
        assertEquals(1L, choices.placeId)
        assertFalse(choices.meetAtPlace)
    }

    @Test
    fun `on a day of a stay, a new outing takes the place and the group of its nearest outing`() {
        fun outing(day: Int, size: Int) = planned(
            choices = OutingChoices(LocalDate.of(2026, 7, day), LocalTime.of(9, 0), groupSize = size, meetAtPlace = true).withPlace(7),
            stayId = 3,
        )

        val choices = newChoices(
            requestedDate = LocalDate.of(2026, 7, 19),
            places = listOf(home, camping),
            stays = listOf(stay),
            outings = listOf(outing(16, 8), outing(18, 6)),
        )

        assertEquals(7L, choices.placeId)
        assertEquals(6, choices.groupSize)
        assertTrue(choices.meetAtPlace)
    }

    @Test
    fun `the starting place follows the day while it is the default one`() {
        val fromHome = OutingChoices(DAY, LocalTime.of(9, 0)).withPlace(1)

        val duringStay = fromHome.onDate(LocalDate.of(2026, 7, 17), listOf(home, camping), listOf(stay))
        assertEquals(7L, duringStay.placeId)

        val none = fromHome.withPlace(null).onDate(LocalDate.of(2026, 7, 17), listOf(home, camping), listOf(stay))
        assertNull(none.placeId)
        assertEquals(LocalDate.of(2026, 7, 17), none.date)
    }

    @Test
    fun `an outing saved without choices keeps its day and walk start in the canyon's hours`() {
        val choices = legacyChoices(planned(), ZoneId.of("Indian/Reunion"))

        assertEquals(DAY, choices.date)
        assertEquals(LocalTime.of(11, 0), choices.anchorTime)
        assertEquals(4, choices.groupSize)
    }

    @Test
    fun `the alert comes the margin and the delays after the latest return`() {
        assertEquals(LocalDateTime.of(2026, 7, 14, 19, 30), alertTime(DAY.atTime(16, 0), marginHours = 3, delayMinutes = 30))
    }

    @Test
    fun `the relative is to be told again only when another time was sent`() {
        val sent = DAY.atTime(18, 0).atZone(PARIS).toInstant()

        assertFalse(alertChangedSince(null, DAY.atTime(19, 0), PARIS))
        assertFalse(alertChangedSince(sent, null, PARIS))
        assertFalse(alertChangedSince(sent, DAY.atTime(18, 0), PARIS))
        assertTrue(alertChangedSince(sent, DAY.atTime(19, 0), PARIS))
    }

    @Test
    fun `the time zone and the sunset come from the points of the canyon`() {
        assertEquals(ZoneId.of("Indian/Reunion"), detail(1, point(GeoPointType.PARKING_AMONT, -21.1, 55.5)).timeZone())
        assertNull(computedSunset(detail(1), DAY, PARIS))
        val sunset = computedSunset(detail(1, point(GeoPointType.ENTREE, 43.95)), DAY, PARIS)!!
        assertTrue("$sunset", sunset > LocalTime.of(20, 30) && sunset < LocalTime.of(21, 45))
    }

    private fun newChoices(
        requestedDate: LocalDate?,
        places: List<Place>,
        stays: List<Stay> = emptyList(),
        outings: List<PlannedOuting> = emptyList(),
    ) = newOutingChoices(
        now = DAY.atTime(8, 5),
        requestedDate = requestedDate,
        requestedPlaceId = 0,
        requestedStayId = 0,
        settings = OutingSettings(defaultGroupSize = 5, defaultGroupLevel = GroupLevel.WITH_BEGINNERS),
        places = places,
        stays = stays,
        outings = outings,
        zone = PARIS,
    )
}

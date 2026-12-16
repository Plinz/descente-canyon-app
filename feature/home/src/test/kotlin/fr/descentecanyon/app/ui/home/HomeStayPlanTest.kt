package fr.descentecanyon.app.ui.home

import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeStayPlanTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 6, 15)

    @Test
    fun `no stay near enough shows nothing`() {
        val far = Stay(7, today.plusDays(8), today.plusDays(10), id = 1)
        val past = Stay(7, today.minusDays(5), today.minusDays(1), id = 2)

        assertNull(buildHomeStay(listOf(far, past), emptyList(), emptyList(), today, zone))
    }

    @Test
    fun `the stay under way wins over a later one and tells its place, days and outings`() {
        val current = Stay(7, today.minusDays(1), today.plusDays(3), id = 1)
        val next = Stay(8, today.plusDays(4), today.plusDays(6), id = 2)
        val start = today.atTime(9, 0).atZone(zone).toInstant()
        val outing = PlannedOuting(42, "Riolan", start, start.plusSeconds(4 * 3600), start.plusSeconds(6 * 3600), stayId = 1)

        val found = buildHomeStay(
            listOf(next, current),
            listOf(Place("Camping", 44.0, 6.8, id = 7)),
            listOf(outing),
            today,
            zone,
        )!!

        assertEquals(1L, found.stay.id)
        assertEquals("Camping", found.placeName)
        assertEquals(1, found.outings)
        assertEquals(listOf(today to listOf("Riolan"), today.plusDays(1) to emptyList()), found.days.map { it.date to it.outings })
    }

    @Test
    fun `a stay starting within a week shows without days, the last day of a stay has no tomorrow`() {
        val soon = Stay(7, today.plusDays(7), today.plusDays(9), id = 3)
        val ending = Stay(7, today.minusDays(2), today, id = 4)

        assertEquals(emptyList<HomeStayDay>(), buildHomeStay(listOf(soon), emptyList(), emptyList(), today, zone)!!.days)
        assertEquals(listOf(today), buildHomeStay(listOf(ending), emptyList(), emptyList(), today, zone)!!.days.map { it.date })
    }

    @Test
    fun `a clock that does not move gives its day once`() = runTest {
        val clock = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), zone)

        assertEquals(listOf(today), clock.todayFlow().toList())
    }

    @Test
    fun `the day is given again after midnight in the zone of the clock`() = runTest {
        // 23:00 in Paris, 21:00 UTC: midnight there is an hour away, though it is the middle of the evening in UTC.
        val start = Instant.parse("2026-06-15T21:00:00Z")
        val clock = object : Clock() {
            override fun getZone(): ZoneId = this@HomeStayPlanTest.zone

            override fun withZone(zone: ZoneId): Clock = this

            override fun instant(): Instant = start.plusMillis(testScheduler.currentTime)
        }

        assertEquals(listOf(today, today.plusDays(1)), clock.todayFlow().take(2).toList())
    }
}

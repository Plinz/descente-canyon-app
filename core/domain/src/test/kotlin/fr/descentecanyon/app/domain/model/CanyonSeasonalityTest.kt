package fr.descentecanyon.app.domain.model

import java.time.LocalDate
import java.time.Month
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CanyonSeasonalityTest {

    // Jan..Dec: a summer canyon, busiest in July and August.
    private val summer = listOf(0, 0, 1, 3, 8, 20, 40, 42, 15, 4, 1, 0)

    @Test
    fun `the usual season and the busiest months come from the descents`() {
        val summary = CanyonSeasonality(descentsByMonth = summer).summary()!!
        assertEquals(Month.MAY, summary.usualFrom)
        assertEquals(Month.SEPTEMBER, summary.usualTo)
        assertEquals(Month.JULY, summary.peakFrom)
        assertEquals(Month.AUGUST, summary.peakTo)
        assertFalse(summary.fromNeighbours)
        assertFalse(summary.isAllYear)
        assertEquals(MonthStanding.PEAK, summary.standing(Month.JULY))
        assertEquals(MonthStanding.USUAL, summary.standing(Month.JUNE))
        assertEquals(MonthStanding.RARE, summary.standing(Month.OCTOBER))
        assertEquals(MonthStanding.OFF, summary.standing(Month.JANUARY))
    }

    @Test
    fun `a southern summer runs over the new year`() {
        val summary = CanyonSeasonality(descentsByMonth = listOf(30, 25, 10, 2, 0, 0, 0, 0, 0, 1, 8, 24)).summary()!!
        assertEquals(Month.NOVEMBER, summary.usualFrom)
        assertEquals(Month.MARCH, summary.usualTo)
        assertEquals(Month.DECEMBER, summary.peakFrom)
        assertEquals(Month.FEBRUARY, summary.peakTo)
    }

    @Test
    fun `a canyon done all year round`() {
        assertTrue(CanyonSeasonality(descentsByMonth = List(12) { 5 }).summary()!!.isAllYear)
    }

    @Test
    fun `too few descents take the neighbours' months, said as such`() {
        val shares = summer.map { it / summer.sum().toDouble() }
        val summary = CanyonSeasonality(
            descentsByMonth = listOf(0, 0, 0, 0, 0, 2, 3, 1, 0, 0, 0, 0),
            neighbourShares = shares,
            neighbourCount = 6,
        )
            .summary()!!
        assertTrue(summary.fromNeighbours)
        assertEquals(6, summary.neighbourCount)
        assertEquals(Month.MAY, summary.usualFrom)
        assertNull(CanyonSeasonality(descentsByMonth = List(12) { 1 }).summary())
    }

    @Test
    fun `the reports read by the page replace the precomputed months once they are more`() {
        val precomputed = CanyonSeasonality(
            descentsByMonth = listOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0),
            profiles = reports(Month.JUNE to 1).monthlyProfiles(),
            neighbourShares = List(12) { 1.0 / 12 },
            neighbourCount = 4,
        )
        // Not loaded yet (or offline): the precomputed months.
        assertSame(precomputed, CanyonSeasonality.best(precomputed, emptyList()))
        val live = CanyonSeasonality.best(precomputed, reports(Month.JUNE to 2, Month.JULY to 3))!!
        assertEquals(5, live.descentCount)
        assertEquals(4, live.neighbourCount)
        assertEquals(3, CanyonSeasonality.best(null, reports(Month.JULY to 3))!!.descentCount)
        assertNull(CanyonSeasonality.best(null, emptyList()))
    }

    @Test
    fun `reports only looked at count for the flows, not for the descents`() {
        val looked = Debit(canyonId = 1, date = LocalDate.of(2025, 7, 3), niveau = NiveauDebit.GROS, isDescended = false)
        val seasonality = CanyonSeasonality.fromReports(reports(Month.JULY to 2) + looked)
        assertEquals(2, seasonality.descentCount)
        assertEquals(3, seasonality.reportCount)
    }

    @Test
    fun `the off-season check reads the precomputed descents`() {
        val check = CanyonSeasonality(descentsByMonth = summer).seasonCheck(LocalDate.of(2026, 1, 10))
        assertEquals(SeasonCheck.OffSeason(Month.JANUARY, 0, summer.sum(), Month.MAY, Month.SEPTEMBER), check)
    }

    private fun reports(vararg perMonth: Pair<Month, Int>): List<Debit> = perMonth.flatMap { (month, count) ->
        List(count) { day -> Debit(canyonId = 1, date = LocalDate.of(2020 + day % 5, month, 1 + day % 28), niveau = NiveauDebit.CORRECT) }
    }
}

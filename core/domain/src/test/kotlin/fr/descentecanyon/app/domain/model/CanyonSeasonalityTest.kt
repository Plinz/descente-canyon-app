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
    fun `the correct flow season is the run of months where correct is reported most`() {
        // Ecouges II: April already correct (4 of 8, the rest high), the summer correct, nothing in winter.
        val season = seasonality(
            Month.APRIL to levels(correct = 4, gros = 1, tresGros = 3),
            Month.MAY to levels(filet = 4, correct = 217, gros = 66),
            Month.JUNE to levels(correct = 305, gros = 49),
            Month.JULY to levels(correct = 422, gros = 42),
            Month.AUGUST to levels(filet = 5, correct = 365),
            Month.SEPTEMBER to levels(filet = 3, correct = 177),
        ).flowSeason()
        assertEquals(FlowSeason.Periods(listOf(MonthPeriod(Month.APRIL, Month.SEPTEMBER))), season)
    }

    @Test
    fun `a month with few descents between two correct ones does not cut the season`() {
        val season = seasonality(
            Month.MARCH to levels(correct = 2, gros = 2),
            Month.APRIL to levels(correct = 2),
            Month.MAY to levels(correct = 25, gros = 9),
            Month.JUNE to levels(correct = 30),
        ).flowSeason()
        assertEquals(FlowSeason.Periods(listOf(MonthPeriod(Month.MARCH, Month.JUNE))), season)
    }

    @Test
    fun `spring and autumn, a trickle in summer, make two periods in the order of the year`() {
        val season = seasonality(
            Month.MARCH to levels(correct = 8),
            Month.APRIL to levels(correct = 12, gros = 3),
            Month.MAY to levels(correct = 10, filet = 4),
            Month.JUNE to levels(correct = 3, filet = 9),
            Month.JULY to levels(filet = 15, sec = 6),
            Month.AUGUST to levels(filet = 8, sec = 10),
            Month.OCTOBER to levels(correct = 6, filet = 2),
            Month.NOVEMBER to levels(correct = 4),
        ).flowSeason()
        assertEquals(
            FlowSeason.Periods(listOf(MonthPeriod(Month.MARCH, Month.MAY), MonthPeriod(Month.OCTOBER, Month.NOVEMBER))),
            season,
        )
    }

    @Test
    fun `only the two longest periods are told, and a lone month needs more descents`() {
        val season = seasonality(
            Month.JANUARY to levels(correct = 4),
            Month.FEBRUARY to levels(filet = 3),
            Month.MARCH to levels(correct = 5),
            Month.APRIL to levels(correct = 5),
            Month.MAY to levels(correct = 5),
            Month.JUNE to levels(filet = 3),
            Month.JULY to levels(correct = 5),
            Month.AUGUST to levels(correct = 5),
            Month.SEPTEMBER to levels(filet = 3),
            Month.OCTOBER to levels(correct = 5),
            Month.NOVEMBER to levels(filet = 5),
        ).flowSeason()
        // January (4 descents) is too thin alone, October is a lone month beaten by longer periods.
        assertEquals(
            FlowSeason.Periods(listOf(MonthPeriod(Month.MARCH, Month.MAY), MonthPeriod(Month.JULY, Month.AUGUST))),
            season,
        )
    }

    @Test
    fun `a southern season runs over the new year`() {
        val season = seasonality(
            Month.NOVEMBER to levels(correct = 6),
            Month.DECEMBER to levels(correct = 9),
            Month.JANUARY to levels(correct = 12),
            Month.FEBRUARY to levels(correct = 7),
            Month.MARCH to levels(filet = 5),
        ).flowSeason()
        assertEquals(FlowSeason.Periods(listOf(MonthPeriod(Month.NOVEMBER, Month.FEBRUARY))), season)
    }

    @Test
    fun `correct every month is all year, and never correct tells the usual flow`() {
        assertEquals(FlowSeason.AllYear, seasonality(*Month.entries.map { it to levels(correct = 3) }.toTypedArray()).flowSeason())
        val dry = seasonality(
            Month.JUNE to levels(filet = 6, correct = 2),
            Month.JULY to levels(filet = 9, sec = 4),
            Month.AUGUST to levels(sec = 8, filet = 3),
        )
        assertEquals(FlowSeason.Usual(NiveauDebit.FILET), dry.flowSeason())
        assertNull(CanyonSeasonality(profiles = emptyList()).flowSeason())
    }

    @Test
    fun `a single descent shows the months, without a season told from it`() {
        val once = seasonality(Month.JULY to levels(correct = 1))
        assertTrue(once.hasDescents)
        assertNull(once.flowSeason())
        assertFalse(seasonality().hasDescents)
        // The flow reported most needs twelve descents; a correct month with three already makes a period.
        assertNull(seasonality(Month.JULY to levels(filet = 6), Month.AUGUST to levels(sec = 5)).flowSeason())
        val twelve = seasonality(Month.JULY to levels(filet = 7), Month.AUGUST to levels(sec = 5))
        assertEquals(FlowSeason.Usual(NiveauDebit.FILET), twelve.flowSeason())
        val sixCorrect = seasonality(Month.JULY to levels(correct = 3), Month.AUGUST to levels(correct = 3))
        assertEquals(FlowSeason.Periods(listOf(MonthPeriod(Month.JULY, Month.AUGUST))), sixCorrect.flowSeason())
    }

    @Test
    fun `the reports read by the page replace the precomputed months once they are more`() {
        val precomputed = CanyonSeasonality(profiles = reports(Month.JUNE to 2).monthlyProfiles(), until = LocalDate.of(2026, 10, 13))
        // Not loaded yet (or offline): the precomputed months.
        assertSame(precomputed, CanyonSeasonality.best(precomputed, emptyList()))
        assertSame(precomputed, CanyonSeasonality.best(precomputed, reports(Month.JUNE to 1)))
        val live = CanyonSeasonality.best(precomputed, reports(Month.JUNE to 2, Month.JULY to 3))!!
        assertEquals(5, live.descentCount)
        assertEquals(3, CanyonSeasonality.best(null, reports(Month.JULY to 3))!!.descentCount)
        assertNull(CanyonSeasonality.best(null, emptyList()))
    }

    @Test
    fun `a flow only looked at counts nowhere`() {
        val looked = Debit(canyonId = 1, date = LocalDate.of(2025, 7, 3), niveau = NiveauDebit.CRUE, isDescended = false)
        val seasonality = CanyonSeasonality.fromReports(reports(Month.JULY to 2) + looked)
        assertEquals(2, seasonality.descentCount)
        assertEquals(0, seasonality.profiles[6].levelCounts[NiveauDebit.CRUE] ?: 0)
    }

    @Test
    fun `the off-season check reads the precomputed descents`() {
        val profiles = summer.mapIndexed { index, count -> profile(Month.of(index + 1), levels(correct = count)) }
        val check = CanyonSeasonality(profiles = profiles).seasonCheck(LocalDate.of(2026, 1, 10))
        assertEquals(SeasonCheck.OffSeason(Month.JANUARY, 0, summer.sum(), Month.MAY, Month.SEPTEMBER), check)
    }

    private fun levels(sec: Int = 0, filet: Int = 0, correct: Int = 0, gros: Int = 0, tresGros: Int = 0): Map<NiveauDebit, Int> = mapOf(
        NiveauDebit.SEC to sec,
        NiveauDebit.FILET to filet,
        NiveauDebit.CORRECT to correct,
        NiveauDebit.GROS to gros,
        NiveauDebit.TRES_GROS to tresGros,
    ).filterValues { it > 0 }

    private fun profile(month: Month, counts: Map<NiveauDebit, Int>) = MonthlyDebitProfile(month, counts.values.sum(), counts)

    private fun seasonality(vararg months: Pair<Month, Map<NiveauDebit, Int>>): CanyonSeasonality {
        val byMonth = months.toMap()
        return CanyonSeasonality(profiles = Month.entries.map { profile(it, byMonth[it].orEmpty()) })
    }

    private fun reports(vararg perMonth: Pair<Month, Int>): List<Debit> = perMonth.flatMap { (month, count) ->
        List(count) { day -> Debit(canyonId = 1, date = LocalDate.of(2020 + day % 5, month, 1 + day % 28), niveau = NiveauDebit.CORRECT) }
    }
}

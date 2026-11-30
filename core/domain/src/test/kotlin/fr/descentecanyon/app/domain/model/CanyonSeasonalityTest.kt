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
    fun `the season is the months descended often, not the months with a correct flow`() {
        // Furon (partie basse): correct nearly every month, but descended ten times in January
        // against two hundred in July; April is often high and still in the season.
        val furon = seasonality(
            Month.JANUARY to levels(correct = 9, tresGros = 1),
            Month.FEBRUARY to levels(correct = 2, gros = 1),
            Month.MARCH to levels(correct = 12, gros = 2, tresGros = 3),
            Month.APRIL to levels(correct = 16, gros = 19, tresGros = 5),
            Month.MAY to levels(correct = 72, gros = 29, tresGros = 5),
            Month.JUNE to levels(filet = 1, correct = 147, gros = 41, tresGros = 4),
            Month.JULY to levels(correct = 195, gros = 15),
            Month.AUGUST to levels(correct = 161, gros = 11, tresGros = 2),
            Month.SEPTEMBER to levels(filet = 1, correct = 127, gros = 4),
            Month.OCTOBER to levels(correct = 39, gros = 7, tresGros = 1),
            Month.NOVEMBER to levels(correct = 8, tresGros = 1),
            Month.DECEMBER to levels(correct = 5),
        )
        val season = furon.season()!!
        assertEquals(
            DescentSeason(listOf(MonthPeriod(Month.APRIL, Month.OCTOBER)), busiest = MonthPeriod(Month.MAY, Month.SEPTEMBER)),
            season,
        )
        assertTrue(Month.APRIL in season)
        assertFalse(Month.MARCH in season)
        assertFalse(season.isAllYear)
    }

    @Test
    fun `a month descended less between two of the season does not cut it`() {
        val season = counts(0, 0, 0, 0, 30, 40, 5, 40, 30, 0, 0, 0).season()!!
        assertEquals(listOf(MonthPeriod(Month.MAY, Month.SEPTEMBER)), season.periods)
        // Its busiest months are the season itself: not told twice.
        assertNull(season.busiest)
    }

    @Test
    fun `spring and autumn make two periods in the order of the year`() {
        // Dry in summer.
        val season = counts(0, 0, 0, 20, 30, 12, 0, 0, 0, 14, 20, 8).season()!!
        assertEquals(listOf(MonthPeriod(Month.APRIL, Month.JUNE), MonthPeriod(Month.OCTOBER, Month.DECEMBER)), season.periods)
        // Busiest in April-May and in November: two periods, not told.
        assertNull(season.busiest)
        // A period with less than a tenth of the descents is left out, even alone beside the season.
        assertEquals(listOf(MonthPeriod(Month.JULY, Month.SEPTEMBER)), counts(0, 8, 0, 0, 0, 0, 30, 40, 30, 0, 0, 0).season()!!.periods)
        // At most the two periods descended most.
        assertEquals(
            listOf(MonthPeriod(Month.MAY, Month.JUNE), MonthPeriod(Month.SEPTEMBER, Month.OCTOBER)),
            counts(10, 10, 0, 0, 20, 20, 0, 0, 15, 15, 0, 0).season()!!.periods,
        )
    }

    @Test
    fun `a southern season runs over the new year`() {
        val season = counts(30, 25, 10, 1, 0, 0, 0, 0, 0, 2, 6, 20).season()!!
        assertEquals(listOf(MonthPeriod(Month.NOVEMBER, Month.MARCH)), season.periods)
        assertEquals(MonthPeriod(Month.DECEMBER, Month.FEBRUARY), season.busiest)
        assertTrue(Month.JANUARY in season)
        assertFalse(Month.JULY in season)
    }

    @Test
    fun `a canyon descended every month is in season all year, busiest in autumn`() {
        // Réunion: done all year, most of all after the rains.
        val season = counts(9, 6, 7, 8, 17, 6, 8, 9, 13, 42, 39, 16).season()!!
        assertTrue(season.isAllYear)
        assertEquals(MonthPeriod(Month.OCTOBER, Month.NOVEMBER), season.busiest)
        assertTrue(Month.FEBRUARY in season)
    }

    @Test
    fun `the usual flow is told when it is not correct`() {
        val dry = seasonality(
            Month.MARCH to levels(sec = 8, correct = 4),
            Month.APRIL to levels(sec = 10, correct = 5),
            Month.MAY to levels(sec = 6, filet = 2, correct = 3),
        )
        assertEquals(NiveauDebit.SEC, dry.season()!!.usualFlow)
        // A tie leaves it correct.
        val even = seasonality(Month.JULY to levels(filet = 10, correct = 10))
        assertNull(even.season()!!.usualFlow)
    }

    @Test
    fun `a few descents show the months, without a season told from them`() {
        val once = seasonality(Month.JULY to levels(correct = 1))
        assertTrue(once.hasDescents)
        assertNull(once.season())
        assertFalse(seasonality().hasDescents)
        assertNull(CanyonSeasonality(profiles = emptyList()).season())
        assertNull(counts(0, 0, 0, 0, 0, 4, 8, 7, 0, 0, 0, 0).season())
        assertEquals(listOf(MonthPeriod(Month.JUNE, Month.AUGUST)), counts(0, 0, 0, 0, 0, 5, 8, 7, 0, 0, 0, 0).season()!!.periods)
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
        assertEquals(SeasonCheck.OffSeason(Month.JANUARY, 0, summer.sum(), listOf(MonthPeriod(Month.MAY, Month.SEPTEMBER))), check)
    }

    private fun levels(sec: Int = 0, filet: Int = 0, correct: Int = 0, gros: Int = 0, tresGros: Int = 0): Map<NiveauDebit, Int> = mapOf(
        NiveauDebit.SEC to sec,
        NiveauDebit.FILET to filet,
        NiveauDebit.CORRECT to correct,
        NiveauDebit.GROS to gros,
        NiveauDebit.TRES_GROS to tresGros,
    ).filterValues { it > 0 }

    private fun profile(month: Month, counts: Map<NiveauDebit, Int>) = MonthlyDebitProfile(month, counts.values.sum(), counts)

    /** Correct descents of each month, January first. */
    private fun counts(vararg perMonth: Int): CanyonSeasonality =
        CanyonSeasonality(profiles = Month.entries.map { profile(it, levels(correct = perMonth[it.ordinal])) })

    private fun seasonality(vararg months: Pair<Month, Map<NiveauDebit, Int>>): CanyonSeasonality {
        val byMonth = months.toMap()
        return CanyonSeasonality(profiles = Month.entries.map { profile(it, byMonth[it].orEmpty()) })
    }

    private fun reports(vararg perMonth: Pair<Month, Int>): List<Debit> = perMonth.flatMap { (month, count) ->
        List(count) { day -> Debit(canyonId = 1, date = LocalDate.of(2020 + day % 5, month, 1 + day % 28), niveau = NiveauDebit.CORRECT) }
    }
}

package fr.descentecanyon.app.domain.model

import java.time.LocalDate
import java.time.Month

/**
 * Whether the month of an outing is in a canyon's usual season, the months the canyon page tells
 * ([DescentSeason]), from the months it was descended in (all years together; a flow only looked at
 * does not count). A canyon descended so rarely that month has a topo, anchors and water of another
 * season: a glacier-fed gorge is done from late summer to winter, when the melt is over, a Pyrenean
 * one rarely in February.
 */
sealed interface SeasonCheck {
    /** Too few descents to tell a season. */
    data object Unknown : SeasonCheck

    data object InSeason : SeasonCheck

    /** [month] is out of the usual season, made of [season] (one or two periods). */
    data class OffSeason(val month: Month, val reportsInMonth: Int, val totalReports: Int, val season: List<MonthPeriod>) : SeasonCheck

    companion object {
        fun of(debits: List<Debit>, date: LocalDate): SeasonCheck = ofDescents(debits.descentsByMonth(), date)

        /** From the descents of each month, January first (the reports of the canyon, or the precomputed ones). */
        fun ofDescents(descentsByMonth: List<Int>, date: LocalDate): SeasonCheck {
            val season = DescentSeason.seasonPeriods(descentsByMonth)
            if (season.isEmpty()) return Unknown
            if (season.any { date.month in it }) return InSeason
            return OffSeason(date.month, descentsByMonth[date.monthValue - 1], descentsByMonth.sum(), season)
        }
    }
}

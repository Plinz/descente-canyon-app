package fr.descentecanyon.app.domain.model

import java.time.LocalDate
import java.time.Month

/**
 * Whether the month of an outing is a usual one for a canyon, judged from the months it was descended
 * in, by its flow reports (all years together; a flow only looked at does not count). A canyon
 * descended so rarely that month has a topo, anchors and water of another season: a glacier-fed gorge
 * is done from late summer to winter, when the melt is over, a Pyrenean one rarely in February.
 */
sealed interface SeasonCheck {
    /** Too few reports to tell a season. */
    data object Unknown : SeasonCheck

    data object InSeason : SeasonCheck

    /** Few reports in [month]; the usual season runs from [usualFrom] to [usualTo]. */
    data class OffSeason(val month: Month, val reportsInMonth: Int, val totalReports: Int, val usualFrom: Month, val usualTo: Month) :
        SeasonCheck

    companion object {
        /** Below this many reports with a level, no season is told. */
        const val MIN_REPORTS = 20

        /** A month with less than this share of the reports is off season. */
        const val OFF_SEASON_SHARE = 0.02

        /** The months with at least this share of the reports make the usual season. */
        const val USUAL_SHARE = 0.05

        fun of(debits: List<Debit>, date: LocalDate): SeasonCheck = ofDescents(debits.descentsByMonth(), date)

        /** From the descents of each month, January first (the reports of the canyon, or the precomputed ones). */
        fun ofDescents(descentsByMonth: List<Int>, date: LocalDate): SeasonCheck {
            val total = descentsByMonth.sum()
            if (total < MIN_REPORTS || descentsByMonth.size != 12) return Unknown
            val inMonth = descentsByMonth[date.monthValue - 1]
            if (inMonth.toDouble() / total >= OFF_SEASON_SHARE) return InSeason
            val usual = longestCircularRun(descentsByMonth.map { it.toDouble() / total >= USUAL_SHARE }) ?: return Unknown
            return OffSeason(date.month, inMonth, total, Month.of(usual.first + 1), Month.of(usual.last + 1))
        }
    }
}

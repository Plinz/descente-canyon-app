package fr.descentecanyon.app.domain.model

import java.time.LocalDate
import java.time.Month

/**
 * When a canyon is descended and with what flow, month by month (January first), all years
 * together. Only the reports that say it was descended ("Parcouru") count: a flow only looked at is
 * most often a canyon given up in flood. Computed in advance from every report of the site
 * (`canyon_seasonality.json`), or from the reports the canyon page has just read when they are more.
 * Only the canyon's own reports: the months of the canyons around say nothing of a glacier-fed or
 * spring-fed one next to them.
 */
data class CanyonSeasonality(
    /** The descents of each month by flow level, twelve months. */
    val profiles: List<MonthlyDebitProfile>,
    /** Last day of the reports counted, for the precomputed months. */
    val until: LocalDate? = null,
) {
    val descentsByMonth: List<Int> get() = profiles.map { it.reportCount }
    val descentCount: Int get() = profiles.sumOf { it.reportCount }

    /** Twelve months with at least one descent: the months are shown, even from a single one. */
    val hasDescents: Boolean get() = profiles.size == 12 && descentCount > 0

    /** When the flow is usually correct; null when the descents are too few to tell. */
    fun flowSeason(): FlowSeason? = FlowSeason.of(profiles)

    /** Whether [date] is in the usual season, from the canyon's descents (a warning quotes them). */
    fun seasonCheck(date: LocalDate): SeasonCheck = SeasonCheck.ofDescents(descentsByMonth, date)

    companion object {
        /** The months of the descents among [debits], the reports of the canyon read from the site. */
        fun fromReports(debits: List<Debit>): CanyonSeasonality =
            CanyonSeasonality(profiles = debits.filter { it.isDescended != false }.monthlyProfiles())

        /**
         * The fullest of the precomputed months and the reports the page has read: the page reads
         * every report of the canyon, newer than the precomputed file, once it has loaded them.
         */
        fun best(precomputed: CanyonSeasonality?, debits: List<Debit>): CanyonSeasonality? {
            val live = fromReports(debits).takeIf { it.descentCount > 0 }
            if (precomputed == null) return live
            return if (live == null || live.descentCount < precomputed.descentCount) precomputed else live
        }
    }
}

/**
 * The months a canyon is usually descended with a correct flow: those with at least
 * [MIN_MONTH_DESCENTS] descents where "Correct" is the flow reported most (a tie counts), a month
 * with fewer descents between two of them not cutting the period. At most the two longest periods
 * (spring and autumn for a Mediterranean canyon at a trickle in summer); a single month needs
 * [MIN_LONE_MONTH_DESCENTS]. Without any, the flow reported most, from [MIN_USUAL_DESCENTS] descents.
 */
sealed interface FlowSeason {
    data object AllYear : FlowSeason

    /** One or two periods in the order of the year; one may run over the new year. */
    data class Periods(val periods: List<MonthPeriod>) : FlowSeason

    /** No month with a correct flow: the flow reported most, all months together. */
    data class Usual(val level: NiveauDebit) : FlowSeason

    companion object {
        const val MIN_MONTH_DESCENTS = 3
        const val MIN_LONE_MONTH_DESCENTS = 5

        /** Below this many descents, the flow reported most is not told: two reports make no habit. */
        const val MIN_USUAL_DESCENTS = 12
        private const val MAX_PERIODS = 2

        fun of(profiles: List<MonthlyDebitProfile>): FlowSeason? {
            if (profiles.size != 12 || profiles.all { it.reportCount == 0 }) return null
            val thin = profiles.map { it.reportCount < MIN_MONTH_DESCENTS }
            val correct = profiles.map { profile ->
                val counts = ORDINAL_DEBIT_LEVELS.map { profile.levelCounts[it] ?: 0 }
                profile.reportCount >= MIN_MONTH_DESCENTS && (profile.levelCounts[NiveauDebit.CORRECT] ?: 0) == counts.max()
            }
            val flags = List(12) { month -> correct[month] || (thin[month] && correct[(month + 11) % 12] && correct[(month + 1) % 12]) }
            if (flags.all { it }) return AllYear
            fun descents(run: MonthRun): Int = run.months().sumOf { profiles[it].reportCount }
            val periods = circularRuns(flags)
                .filter { run -> run.length >= 2 || descents(run) >= MIN_LONE_MONTH_DESCENTS }
                // The longest first, then the most descended.
                .sortedWith(compareByDescending(MonthRun::length).thenByDescending(::descents))
                .take(MAX_PERIODS)
                .sortedBy { it.start }
                .map { MonthPeriod(Month.of(it.start + 1), Month.of(it.last + 1)) }
            if (periods.isNotEmpty()) return Periods(periods)
            if (profiles.sumOf { it.reportCount } < MIN_USUAL_DESCENTS) return null
            val usual = ORDINAL_DEBIT_LEVELS.maxBy { level -> profiles.sumOf { it.levelCounts[level] ?: 0 } }
            return Usual(usual)
        }
    }
}

/** From [from] to [to], both included; [to] may come before [from] over the new year. */
data class MonthPeriod(val from: Month, val to: Month)

/** Months from index [start] (January = 0) for [length] months, the year going round. */
internal data class MonthRun(val start: Int, val length: Int) {
    val last: Int get() = (start + length - 1) % 12

    fun months(): List<Int> = List(length) { (start + it) % 12 }
}

/** The runs of months flagged in [flags] (January first), the year going round, in the order of their start. */
internal fun circularRuns(flags: List<Boolean>): List<MonthRun> {
    if (flags.none { it }) return emptyList()
    if (flags.all { it }) return listOf(MonthRun(0, 12))
    return (0 until 12)
        // A run starts after a month out of it.
        .filter { start -> flags[start] && !flags[(start + 11) % 12] }
        .map { start ->
            var length = 0
            while (flags[(start + length) % 12]) length++
            MonthRun(start, length)
        }
}

/** Descents of each month, January first: reports with a level that do not say the canyon was only looked at. */
fun List<Debit>.descentsByMonth(): List<Int> {
    val counts = IntArray(12)
    forEach { debit ->
        if (debit.isDescended != false && debit.niveau != NiveauDebit.INCONNU) counts[debit.date.monthValue - 1]++
    }
    return counts.toList()
}

/**
 * The longest run of months flagged in [flags] (January first), the year going round: a southern
 * summer runs from December to March. Its first and last month indexes (the last may be below the
 * first), null if none.
 */
internal fun longestCircularRun(flags: List<Boolean>): IntRange? = circularRuns(flags).maxByOrNull { it.length }?.let { it.start..it.last }

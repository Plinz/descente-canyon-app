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

    /** When the canyon is usually descended; null when the descents are too few to tell. */
    fun season(): DescentSeason? = DescentSeason.of(profiles)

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
 * When a canyon is usually descended, told from how often it is descended each month (the bars of
 * its chart), not from the flow reported: a canyon is descended when its flow is correct, so
 * "Correct" is the flow of two descents in three whatever the month, and a month descended ten
 * times would weigh as much as one descended two hundred times.
 *
 * The season: the months descended at least [SEASON_SHARE_OF_BUSIEST] as often as the busiest one
 * (and [MIN_MONTH_DESCENTS] times), a month below it between two of them not cutting the period. At
 * most the two periods descended most, each with [MIN_PERIOD_SHARE] of the descents (spring and
 * autumn for a Mediterranean canyon dry in summer). Told from [MIN_DESCENTS] descents.
 */
data class DescentSeason(
    /** One or two periods in the order of the year (one may run over the new year), or the whole year. */
    val periods: List<MonthPeriod>,
    /**
     * The months descended at least [BUSY_SHARE_OF_BUSIEST] as often as the busiest one, when they
     * make a single period shorter than the season.
     */
    val busiest: MonthPeriod? = null,
    /** The flow reported most in the season when it is not correct: a canyon most often dry. */
    val usualFlow: NiveauDebit? = null,
) {
    val isAllYear: Boolean get() = periods.singleOrNull()?.isAllYear == true

    operator fun contains(month: Month): Boolean = periods.any { month in it }

    companion object {
        /** Below this many descents, no season is told: the chart and its count only. */
        const val MIN_DESCENTS = 20
        const val MIN_MONTH_DESCENTS = 2
        const val SEASON_SHARE_OF_BUSIEST = 1.0 / 6
        const val BUSY_SHARE_OF_BUSIEST = 0.5
        const val MIN_PERIOD_SHARE = 0.10
        private const val MAX_PERIODS = 2

        fun of(profiles: List<MonthlyDebitProfile>): DescentSeason? {
            if (profiles.size != 12) return null
            val descents = profiles.map { it.reportCount }
            val periods = seasonPeriods(descents)
            if (periods.isEmpty()) return null
            val months = periods.flatMap { it.months() }.toSet()
            val busiest = seasonPeriods(descents, BUSY_SHARE_OF_BUSIEST).singleOrNull()
                ?.takeIf { busy -> busy.months().toSet().let { it != months && months.containsAll(it) } }
            val inSeason = ORDINAL_DEBIT_LEVELS.associateWith { level ->
                profiles.filter { it.month.ordinal in months }.sumOf { it.levelCounts[level] ?: 0 }
            }
            // Correct wins a tie.
            val usual = ORDINAL_DEBIT_LEVELS.filter { it != NiveauDebit.CORRECT }.maxBy { inSeason.getValue(it) }
                .takeIf { inSeason.getValue(it) > inSeason.getValue(NiveauDebit.CORRECT) }
            return DescentSeason(periods, busiest, usual)
        }

        /**
         * The periods of the months descended at least [share] as often as the busiest one, from
         * the descents of each month (January first); empty below [MIN_DESCENTS].
         */
        fun seasonPeriods(descents: List<Int>, share: Double = SEASON_SHARE_OF_BUSIEST): List<MonthPeriod> {
            val total = descents.sum()
            if (descents.size != 12 || total < MIN_DESCENTS) return emptyList()
            val threshold = maxOf(descents.max() * share, MIN_MONTH_DESCENTS.toDouble())
            val busy = descents.map { it >= threshold }
            val flags = List(12) { month -> busy[month] || (busy[(month + 11) % 12] && busy[(month + 1) % 12]) }
            fun descentsIn(run: MonthRun): Int = run.months().sumOf { descents[it] }
            return circularRuns(flags)
                .filter { descentsIn(it) >= MIN_PERIOD_SHARE * total }
                .sortedByDescending(::descentsIn)
                .take(MAX_PERIODS)
                .sortedBy { it.start }
                .map { MonthPeriod(Month.of(it.start + 1), Month.of(it.last + 1)) }
        }
    }
}

/** From [from] to [to], both included; [to] may come before [from] over the new year. */
data class MonthPeriod(val from: Month, val to: Month) {
    val isAllYear: Boolean get() = from == Month.JANUARY && to == Month.DECEMBER

    operator fun contains(month: Month): Boolean = if (from <= to) month in from..to else month >= from || month <= to

    /** Month indexes (January = 0), in the order of the period. */
    internal fun months(): List<Int> {
        val length = (to.value - from.value + 12) % 12 + 1
        return List(length) { (from.value - 1 + it) % 12 }
    }
}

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

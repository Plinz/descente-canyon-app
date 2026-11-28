package fr.descentecanyon.app.domain.model

import java.time.LocalDate
import java.time.Month

/**
 * When a canyon is descended and with what flow, month by month (January first), all years
 * together: computed in advance from every report of the site (`canyon_seasonality.json`), or from
 * the reports the canyon page has just read when they are more. A canyon with too few descents of
 * its own takes the months of its neighbours (same area, similar altitude), said as such.
 */
data class CanyonSeasonality(
    /** Reports of each month saying the canyon was descended (older ones, which do not say, count). */
    val descentsByMonth: List<Int>,
    /** Flow levels reported each month, descended or only looked at; empty without reports. */
    val profiles: List<MonthlyDebitProfile> = emptyList(),
    /** Share of the descents of each month of the canyons around, when this one has too few. */
    val neighbourShares: List<Double>? = null,
    val neighbourCount: Int = 0,
    /** Last day of the reports counted, for the precomputed months. */
    val until: LocalDate? = null,
) {
    val descentCount: Int get() = descentsByMonth.sum()
    val reportCount: Int get() = profiles.sumOf { it.reportCount }

    /** The season told by the canyon's own descents, or else by its neighbours; null when neither can. */
    fun summary(): SeasonSummary? = when {
        descentCount >= SeasonCheck.MIN_REPORTS ->
            SeasonSummary.of(descentsByMonth.map { it.toDouble() / descentCount }, fromNeighbours = false, descentCount, 0)

        neighbourShares != null && neighbourShares.size == 12 && neighbourCount > 0 ->
            SeasonSummary.of(neighbourShares, fromNeighbours = true, descentCount, neighbourCount)

        else -> null
    }

    /** Whether [date] is in the usual season, from the canyon's own descents (a warning quotes them). */
    fun seasonCheck(date: LocalDate): SeasonCheck = SeasonCheck.ofDescents(descentsByMonth, date)

    companion object {
        /** The months of [debits], the reports of the canyon read from the site. */
        fun fromReports(debits: List<Debit>): CanyonSeasonality = CanyonSeasonality(
            descentsByMonth = debits.descentsByMonth(),
            profiles = debits.monthlyProfiles(),
        )

        /**
         * The fullest of the precomputed months and the reports the page has read: the page reads
         * every report of the canyon, newer than the precomputed file, once it has loaded them.
         * The neighbours' season stays for a canyon still short of descents.
         */
        fun best(precomputed: CanyonSeasonality?, debits: List<Debit>): CanyonSeasonality? {
            val live = fromReports(debits).takeIf { it.reportCount > 0 }
            if (precomputed == null) return live
            if (live == null || live.reportCount < precomputed.reportCount) return precomputed
            return live.copy(neighbourShares = precomputed.neighbourShares, neighbourCount = precomputed.neighbourCount)
        }
    }
}

/**
 * The season of a canyon in words: the usual months (each with at least [SeasonCheck.USUAL_SHARE]
 * of the descents, the longest run, the year going round) and the busiest ones (within
 * [PEAK_RATIO] of the busiest month).
 */
data class SeasonSummary(
    /** Share of the descents of each month, January first. */
    val shares: List<Double>,
    val usualFrom: Month?,
    val usualTo: Month?,
    val peakFrom: Month?,
    val peakTo: Month?,
    val fromNeighbours: Boolean,
    val descentCount: Int,
    val neighbourCount: Int,
) {
    val isAllYear: Boolean get() = usualFrom != null && usualTo != null && (usualTo.value % 12) + 1 == usualFrom.value

    fun share(month: Month): Double = shares[month.value - 1]

    fun standing(month: Month): MonthStanding {
        val share = share(month)
        val max = shares.max()
        return when {
            max > 0.0 && share >= max * PEAK_RATIO -> MonthStanding.PEAK
            share >= SeasonCheck.USUAL_SHARE -> MonthStanding.USUAL
            share >= SeasonCheck.OFF_SEASON_SHARE -> MonthStanding.RARE
            else -> MonthStanding.OFF
        }
    }

    companion object {
        /** A month with at least this share of the busiest month's descents is one of the busiest. */
        const val PEAK_RATIO = 0.75

        fun of(shares: List<Double>, fromNeighbours: Boolean, descentCount: Int, neighbourCount: Int): SeasonSummary {
            val usual = longestCircularRun(shares.map { it >= SeasonCheck.USUAL_SHARE })
            val max = shares.max()
            val peak = if (max > 0.0) longestCircularRun(shares.map { it >= max * PEAK_RATIO }) else null
            return SeasonSummary(
                shares = shares,
                usualFrom = usual?.let { Month.of(it.first + 1) },
                usualTo = usual?.let { Month.of(it.last + 1) },
                peakFrom = peak?.let { Month.of(it.first + 1) },
                peakTo = peak?.let { Month.of(it.last + 1) },
                fromNeighbours = fromNeighbours,
                descentCount = descentCount,
                neighbourCount = neighbourCount,
            )
        }
    }
}

enum class MonthStanding {
    /** Among the busiest months. */
    PEAK,

    /** A month of the usual season. */
    USUAL,

    /** Descended now and then. */
    RARE,

    /** Hardly ever descended. */
    OFF,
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
internal fun longestCircularRun(flags: List<Boolean>): IntRange? {
    if (flags.none { it }) return null
    if (flags.all { it }) return 0..11
    var best: IntRange? = null
    for (start in 0 until 12) {
        // A run starts after a month out of it.
        if (!flags[start] || flags[(start + 11) % 12]) continue
        var length = 0
        while (length < 12 && flags[(start + length) % 12]) length++
        if (best == null || length > best.count()) best = start until start + length
    }
    return best?.let { it.first..(it.last % 12) }
}

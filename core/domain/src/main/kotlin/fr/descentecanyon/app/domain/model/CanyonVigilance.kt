package fr.descentecanyon.app.domain.model

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** What Météo-France's vigilance warns of and can raise a torrent. */
enum class VigilancePhenomenon { STORM, RAIN, FLOOD }

/** The colours above green. */
enum class VigilanceLevel { YELLOW, ORANGE, RED }

data class VigilanceDepartment(val name: String, val officialUrl: String)

/** A colour set on [department] from [from] to [until]. */
data class VigilanceWarning(
    val phenomenon: VigilancePhenomenon,
    val level: VigilanceLevel,
    val department: String,
    val from: Instant,
    val until: Instant,
) {
    /** The part common with [start]..[end] is not empty. */
    fun overlaps(start: Instant, end: Instant): Boolean = from.isBefore(end) && until.isAfter(start)
}

/** The last bulletin read: it says something of the time from [from] to [until] only (today and tomorrow). */
data class VigilanceBulletin(val issuedAt: Instant, val from: Instant, val until: Instant, val warnings: List<VigilanceWarning>) {

    /**
     * No later bulletin should have come since: Météo-France issues one at 06:00 and one at 16:00
     * every day (Paris time), and more when the weather calls for it. Without network, or when the
     * reading stopped, the bulletin kept ends up missing one of these.
     */
    fun isCurrent(now: Instant): Boolean = !issuedAt.isBefore(lastExpected(now).minus(EARLY))

    private fun lastExpected(now: Instant): Instant {
        val arrived = now.minus(LATE).atZone(PARIS)
        val time = DAILY_TIMES.lastOrNull { !it.isAfter(arrived.toLocalTime()) }
        val day = if (time != null) arrived.toLocalDate() else arrived.toLocalDate().minusDays(1)
        return day.atTime(time ?: DAILY_TIMES.last()).atZone(PARIS).toInstant()
    }

    private companion object {
        val DAILY_TIMES: List<LocalTime> = listOf(LocalTime.of(6, 0), LocalTime.of(16, 0))

        /** A bulletin comes up to that long after its time, or a little before. */
        val LATE: Duration = Duration.ofMinutes(60)
        val EARLY: Duration = Duration.ofMinutes(30)
    }
}

/** What the vigilance says of a moment or of an outing. Never "no danger": green leaves local storms possible. */
sealed interface VigilanceStatus {
    /**
     * [warnings] above green, the worst first. From an older bulletin ([isCurrent] false) they are
     * still shown, with its time: a warning is not dropped because the network is gone.
     */
    data class Warned(val warnings: List<VigilanceWarning>, val isCurrent: Boolean) : VigilanceStatus {
        val worst: VigilanceWarning get() = warnings.first()
    }

    data object Green : VigilanceStatus
}

/**
 * Météo-France's vigilance for a canyon: the departments its catchment reaches, and the last bulletin
 * read. When the bulletin says nothing (too old, or the hours are beyond tomorrow), nothing is shown: the
 * app gives information, not the lack of it (the user's choice, 2026-12-26).
 */
data class CanyonVigilance(val departments: List<VigilanceDepartment>, val bulletin: VigilanceBulletin) {

    /** From [now] on: the warnings left today first, else tomorrow's. Null when green or not known. */
    fun warnedAt(now: Instant): VigilanceStatus.Warned? {
        val midnight = now.atZone(PARIS).toLocalDate().plusDays(1).atStartOfDay(PARIS).toInstant()
        val toCome = bulletin.warnings.filter { it.until.isAfter(now) }
        val shown = toCome.filter { it.from.isBefore(midnight) }.ifEmpty { toCome }
        return if (shown.isEmpty()) null else VigilanceStatus.Warned(shown.sortedWith(WORST_FIRST), bulletin.isCurrent(now))
    }

    /** During [start]..[end], as known at [now]. Null when not known. */
    fun statusDuring(start: Instant, end: Instant, now: Instant): VigilanceStatus? {
        val during = bulletin.warnings.filter { it.overlaps(start, end) }
        return when {
            during.isNotEmpty() -> VigilanceStatus.Warned(during.sortedWith(WORST_FIRST), bulletin.isCurrent(now))

            // Green only from a current bulletin, for hours it covers to the end.
            bulletin.isCurrent(now) && !bulletin.until.isBefore(end) -> VigilanceStatus.Green

            else -> null
        }
    }

    companion object {
        /** The hours of the bulletins and of the canyons of mainland France. */
        val ZONE: ZoneId = PARIS

        private val WORST_FIRST = compareByDescending<VigilanceWarning> { it.level }.thenBy { it.from }.thenBy { it.phenomenon }
    }
}

private val PARIS: ZoneId = ZoneId.of("Europe/Paris")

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

    /** The last bulletin read is too old to say that all is green. */
    data object Outdated : VigilanceStatus

    /** The bulletin does not go that far (it covers today and tomorrow). */
    data object NotYet : VigilanceStatus
}

/**
 * Météo-France's vigilance for a canyon: the departments its catchment reaches, and the last bulletin
 * read. No [bulletin] overseas, where it can only be read on the official page.
 */
data class CanyonVigilance(val departments: List<VigilanceDepartment>, val bulletin: VigilanceBulletin?) {

    /** From [now] on: what is left of today first, else tomorrow. Null without a bulletin. */
    fun statusAt(now: Instant): VigilanceStatus? {
        val bulletin = bulletin ?: return null
        val midnight = now.atZone(PARIS).toLocalDate().plusDays(1).atStartOfDay(PARIS).toInstant()
        val toCome = bulletin.warnings.filter { it.until.isAfter(now) }
        val shown = toCome.filter { it.from.isBefore(midnight) }.ifEmpty { toCome }
        return when {
            shown.isNotEmpty() -> VigilanceStatus.Warned(shown.sortedWith(WORST_FIRST), bulletin.isCurrent(now))
            bulletin.isCurrent(now) && bulletin.until.isAfter(now) -> VigilanceStatus.Green
            else -> VigilanceStatus.Outdated
        }
    }

    /** During [start]..[end], as known at [now]. Null without a bulletin. */
    fun statusDuring(start: Instant, end: Instant, now: Instant): VigilanceStatus? {
        val bulletin = bulletin ?: return null
        val during = bulletin.warnings.filter { it.overlaps(start, end) }
        return when {
            during.isNotEmpty() -> VigilanceStatus.Warned(during.sortedWith(WORST_FIRST), bulletin.isCurrent(now))

            !bulletin.isCurrent(now) -> VigilanceStatus.Outdated

            // Green only for hours the bulletin covers to the end.
            bulletin.until.isBefore(end) -> VigilanceStatus.NotYet

            else -> VigilanceStatus.Green
        }
    }

    companion object {
        /** The hours of the bulletins and of the canyons of mainland France. */
        val ZONE: ZoneId = PARIS

        private val WORST_FIRST = compareByDescending<VigilanceWarning> { it.level }.thenBy { it.from }.thenBy { it.phenomenon }
    }
}

private val PARIS: ZoneId = ZoneId.of("Europe/Paris")

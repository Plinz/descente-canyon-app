package fr.descentecanyon.app.ui.home

import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/** A stay starting within this many days shows on the home screen. */
internal const val STAY_SOON_DAYS = 7L

/** The longest wait before the day is read again: a sleeping phone may wake the timer late. */
private val DAY_RECHECK_INTERVAL: Duration = Duration.ofMinutes(30)

/**
 * The stay to show on [today]: the one under way, else the next one starting soon, with its place and
 * what is planned today and tomorrow. Null when there is none.
 */
internal fun buildHomeStay(
    stays: List<Stay>,
    places: List<Place>,
    outings: List<PlannedOuting>,
    today: LocalDate,
    zone: ZoneId,
): HomeStay? {
    val stay = stays.firstOrNull { it.covers(today) }
        ?: stays.firstOrNull { it.start.isAfter(today) && !it.start.isAfter(today.plusDays(STAY_SOON_DAYS)) }
        ?: return null
    val ofStay = outings.filter(stay::includes)
    return HomeStay(
        stay = stay,
        placeName = places.firstOrNull { it.id == stay.placeId }?.name,
        today = today,
        days = listOf(today, today.plusDays(1)).filter(stay::covers).map { day ->
            HomeStayDay(day, ofStay.filter { it.dayIn(zone) == day }.map { it.title })
        },
        outings = ofStay.size,
    )
}

/**
 * Today's date, given again when the day changes, so a screen left open past midnight does not keep
 * yesterday. Stops waiting when [clock] does not move (tests).
 */
internal fun Clock.todayFlow(): Flow<LocalDate> = flow {
    var now = instant()
    while (true) {
        val today = now.atZone(zone).toLocalDate()
        emit(today)
        val midnight = today.plusDays(1).atStartOfDay(zone).toInstant()
        val wait = minOf(Duration.between(now, midnight), DAY_RECHECK_INTERVAL)
        delay(wait.toMillis().coerceAtLeast(1))
        val later = instant()
        if (!later.isAfter(now)) break
        now = later
    }
}.distinctUntilChanged()

package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonTimeZone
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingSchedule
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.SunCalculator
import fr.descentecanyon.app.domain.model.defaultFor
import fr.descentecanyon.app.domain.model.placeOnNewDate
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

// The days and times of an outing, computed from what the plan knows: no state, no I/O.

/** When the sheet does not give every duration, the relative is told a full day. */
internal val UNKNOWN_DURATION_ASSUMPTION: Duration = Duration.ofHours(8)

private const val LATEST_SAME_DAY_START_HOUR = 13
private const val DEFAULT_HOUR = 9
private const val QUARTER_MINUTES = 15

/** A default start is not earlier: the group could not leave sooner. */
private val EARLIEST_DEFAULT_START: LocalTime = LocalTime.of(6, 0)

/** Today at the next quarter hour in the morning, else tomorrow at nine. */
internal fun defaultChoices(now: LocalDateTime): OutingChoices = if (now.hour < LATEST_SAME_DAY_START_HOUR) {
    val minutes = now.minute
    val next = now.withSecond(0).withNano(0).plusMinutes(((QUARTER_MINUTES - minutes % QUARTER_MINUTES) % QUARTER_MINUTES).toLong())
    OutingChoices(date = next.toLocalDate(), anchorTime = next.toLocalTime())
} else {
    OutingChoices(date = now.toLocalDate().plusDays(1), anchorTime = LocalTime.of(DEFAULT_HOUR, 0))
}

/**
 * A new outing: today or tomorrow, from the place of the day. During a stay the group is the one
 * of its outing nearest in days, the same people most of the time; else the one of the settings.
 * A requested id of 0 asks for none.
 */
internal fun newOutingChoices(
    now: LocalDateTime,
    requestedDate: LocalDate?,
    requestedPlaceId: Long,
    requestedStayId: Long,
    settings: OutingSettings,
    places: List<Place>,
    stays: List<Stay>,
    outings: List<PlannedOuting>,
    zone: ZoneId,
): OutingChoices {
    val default = defaultChoices(now)
    val date = requestedDate ?: default.date
    val time = if (date == default.date) default.anchorTime else LocalTime.of(DEFAULT_HOUR, 0)
    val stay = stays.firstOrNull { it.id == requestedStayId }
    val place = places.firstOrNull { it.id == (stay?.placeId ?: requestedPlaceId) } ?: places.defaultFor(date, stays)
    val group = (stay ?: stays.firstOrNull { it.covers(date) && it.placeId == place?.id })
        ?.let { ofDay -> outings.filter(ofDay::includes).minByOrNull { abs(it.dayIn(zone).toEpochDay() - date.toEpochDay()) } }
        ?.choices
    return OutingChoices(
        date = date,
        anchorTime = time,
        groupSize = group?.groupSize ?: settings.defaultGroupSize,
        groupLevel = group?.groupLevel ?: settings.defaultGroupLevel,
        meetAtPlace = group?.meetAtPlace ?: false,
    ).withPlace(place?.id)
}

/** An outing saved before choices were kept: its day and walk start. */
internal fun legacyChoices(outing: PlannedOuting, zone: ZoneId): OutingChoices {
    val start = outing.start.atZone(zone).toLocalDateTime()
    return OutingChoices(date = start.toLocalDate(), anchorTime = start.toLocalTime(), groupSize = outing.groupSize ?: 4)
}

/** The choices moved to [date]: the starting place follows the day while it is the default one. */
internal fun OutingChoices.onDate(date: LocalDate, places: List<Place>, stays: List<Stay>): OutingChoices {
    val newPlaceId = places.placeOnNewDate(placeId, this.date, date, stays)
    return if (newPlaceId == placeId) copy(date = date) else copy(date = date).withPlace(newPlaceId)
}

/**
 * A day ahead starts at nine by default; when the group would then be back after the sunset, it
 * starts at the [latestAnchor] that keeps it in daylight, at a quarter hour. Null when [anchorTime]
 * stays: already early enough, or the group could not leave that soon.
 */
internal fun earlierStart(latestAnchor: LocalTime, anchorTime: LocalTime): LocalTime? {
    val earlier = latestAnchor.withMinute(latestAnchor.minute - latestAnchor.minute % QUARTER_MINUTES).withSecond(0).withNano(0)
    return earlier.takeIf { it < anchorTime && it >= EARLIEST_DEFAULT_START }
}

/** Most likely return to the car. */
internal fun OutingSchedule.expectedBackAtCar(): LocalDateTime = backAtCar?.estimate ?: walkStart.plus(UNKNOWN_DURATION_ASSUMPTION)

/** Return to the car if every step takes long. */
internal fun OutingSchedule.latestBackAtCar(): LocalDateTime = backAtCar?.latest ?: walkStart.plus(UNKNOWN_DURATION_ASSUMPTION)

/** The relative calls for help: the margin after the latest return, and the delays announced since. */
internal fun alertTime(latestBack: LocalDateTime, marginHours: Int, delayMinutes: Int): LocalDateTime =
    latestBack.plusHours(marginHours.toLong()).plusMinutes(delayMinutes.toLong())

/** The relative was sent another alert time than the one planned now. */
internal fun alertChangedSince(informedAlertAt: Instant?, alertAt: LocalDateTime?, zone: ZoneId): Boolean =
    informedAlertAt != null && alertAt != null && informedAlertAt != alertAt.toInstant(zone)

/** The outing to keep for the plan on screen; null while its times cannot be computed. */
internal fun OutingPlanUiState.toPlannedOuting(): PlannedOuting? {
    val canyon = canyon?.canyon ?: return null
    val schedule = schedule ?: return null
    return PlannedOuting(
        canyonId = canyon.id,
        canyonName = canyon.nom,
        start = schedule.walkStart.toInstant(zone),
        expectedBack = expectedBack?.toInstant(zone) ?: return null,
        alertAt = alertAt?.toInstant(zone) ?: return null,
        latestBack = latestBack?.toInstant(zone) ?: return null,
        departure = schedule.leavePlace?.toInstant(zone),
        groupSize = choices.groupSize,
        choices = choices.copy(
            nextCanyons = choices.nextCanyons.mapIndexed { index, next ->
                val previousEnd = if (index == 0) schedule.descentEnd else schedule.nextCanyons.getOrNull(index - 1)?.descentEnd
                next.copy(from = previousEnd?.estimate?.toInstant(zone))
            },
        ),
    )
}

/** What of a planned outing moves its notifications and the messages: a change of these is kept. */
internal fun PlannedOuting.followedTimes(): List<Any?> =
    listOf(start, expectedBack, latestBack, alertAt, departure, groupSize, choices?.nextCanyons?.map { it.from })

/** The canyon's time zone, offline, from its country and the position of its parking or first point. */
internal fun CanyonDetail.timeZone(): ZoneId? {
    val point = geoPoints.firstOrNull { it.type == GeoPointType.PARKING_AMONT } ?: geoPoints.firstOrNull()
    return CanyonTimeZone.of(canyon.pays, point?.latitude, point?.longitude)
}

/** Offline sunset at the start of the canyon (parking, else entry, else any point). */
internal fun computedSunset(detail: CanyonDetail, date: LocalDate, zone: ZoneId): LocalTime? {
    val point = detail.geoPoints.firstOrNull { it.type == GeoPointType.PARKING_AMONT }
        ?: detail.geoPoints.firstOrNull { it.type == GeoPointType.ENTREE }
        ?: detail.geoPoints.firstOrNull()
        ?: return null
    return SunCalculator.sunTimes(date, point.latitude, point.longitude, zone).sunset
}

private fun LocalDateTime.toInstant(zone: ZoneId): Instant = atZone(zone).toInstant()

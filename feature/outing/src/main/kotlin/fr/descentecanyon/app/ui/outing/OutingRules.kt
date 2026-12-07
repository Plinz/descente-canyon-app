package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingLink
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.ReceivedShare
import fr.descentecanyon.app.domain.model.SharedContent
import fr.descentecanyon.app.domain.model.SharedOuting
import fr.descentecanyon.app.domain.model.SharedPlace
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.haversineKm
import java.time.LocalDate

// Which outing, stay, place or link version applies: the checks made before reading or writing.

/** A place of a link this close to one of the phone's places is that place. */
private const val SAME_PLACE_KM = 0.15

/** The day of an outing received, when it can still be planned on it: a day gone by is planned again, like a route. */
internal fun dayStillAhead(day: LocalDate?, today: LocalDate): LocalDate? = day?.takeIf { !it.isBefore(today) }

/** The outing of this phone that a link names: added from this link already, else of the same canyon that day. */
internal fun List<PlannedOuting>.outingOfLink(canyonId: Int, code: String?, day: LocalDate?): PlannedOuting? =
    firstOrNull { code != null && it.choices?.link?.code == code }
        ?: day?.let { firstOrNull { it.canyonId == canyonId && it.choices?.date == day } }

/** The outing of the canyon to open: the one of [date] when a day is asked, else the first. */
internal fun List<PlannedOuting>.outingOfCanyon(canyonId: Int, date: LocalDate?): PlannedOuting? =
    firstOrNull { it.canyonId == canyonId && (date == null || it.choices?.date == date) }

/** The outing already has what the link of [code] holds at [version]. */
internal fun PlannedOuting.holdsLinkVersion(code: String?, version: Int): Boolean =
    choices?.link?.let { it.code == code && it.version >= version } == true

/** The link of someone else the outing was added from, whose changes are offered. */
internal fun PlannedOuting.followedLink(): OutingLink? = choices?.link?.takeIf { !it.isOwn && it.code.isNotEmpty() }

/** The outing the link holds now, when it is newer than [link] and still of this canyon. */
internal fun ReceivedShare.newerOutingThan(link: OutingLink, canyonId: Int): SharedOuting? =
    (content as? SharedContent.Outing)?.outing?.takeIf { version > link.version && it.canyonId == canyonId }

/**
 * A route from a link (or a day gone by): their group, at the time and from the place of a new outing
 * of this phone. The day is the link's own when it names one, else the one of the new outing.
 */
internal fun SharedOuting.asRouteChoices(initial: OutingChoices): OutingChoices = copy(timing = null, meetAtPlace = false, place = null)
    .toChoices(initial.date, null, null)
    .copy(anchorTime = initial.anchorTime)
    .withPlace(initial.placeId)

/** The nearest of the phone's places close enough to be the one a link names. */
internal fun List<Place>.samePlaceAs(place: SharedPlace): Place? =
    filter { haversineKm(it.latitude, it.longitude, place.latitude, place.longitude) <= SAME_PLACE_KM }
        .minByOrNull { haversineKm(it.latitude, it.longitude, place.latitude, place.longitude) }

/**
 * The stay a kept outing belongs to: the one it had, else the one it is planned for; none once the
 * outing is moved out of it. A stay not read yet is trusted.
 */
internal fun stayIdFor(saved: PlannedOuting?, requestedStayId: Long, stays: List<Stay>, date: LocalDate): Long? =
    (saved?.stayId ?: requestedStayId.takeIf { it > 0 })
        ?.takeIf { id -> stays.firstOrNull { it.id == id }?.covers(date) != false }

package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonChain
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonLink
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingPhase
import fr.descentecanyon.app.domain.model.Shuttle
import fr.descentecanyon.app.domain.model.haversineKm
import fr.descentecanyon.app.domain.model.meetingParking
import fr.descentecanyon.app.domain.model.normalizeForSearch

// Several canyons chained in one outing: which can follow, how the choices change, what links them.

private const val NEARBY_KM = 30.0
private const val MAX_CANDIDATES = 20

/**
 * Around the last canyon of the outing ([outingIds], in their order), or matching [query]: first
 * those the topos say follow it ([chains], by the canyon they start from), then the nearest; the
 * canyons of the outing left out.
 */
internal fun canyonCandidates(
    catalog: List<CanyonSearchItem>,
    query: String,
    outingIds: List<Int>,
    chains: Map<Int, List<CanyonChain>>,
): List<CanyonCandidate> {
    val origin = catalog.firstOrNull { it.id == outingIds.last() }
    val following = chains[outingIds.last()].orEmpty().filter { it.link != null }.associateBy { it.toCanyonId }
    val text = query.normalizeForSearch()
    return catalog.asSequence()
        .filter { it.id !in outingIds }
        .filter { text.isEmpty() || it.normalizedNom.contains(text) || it.normalizedNomComplet.contains(text) }
        .map { item -> CanyonCandidate(item.id, item.nom, item.cotation, origin?.distanceKmTo(item), following[item.id]) }
        .filter { text.isNotEmpty() || it.chain != null || (it.distanceKm != null && it.distanceKm <= NEARBY_KM) }
        .sortedWith(compareBy<CanyonCandidate> { it.chain == null }.thenBy(nullsLast()) { it.distanceKm })
        .take(MAX_CANDIDATES)
        .toList()
}

private fun CanyonSearchItem.distanceKmTo(other: CanyonSearchItem): Double? {
    val latitude = representativeLat ?: return null
    val longitude = representativeLng ?: return null
    val otherLatitude = other.representativeLat ?: return null
    val otherLongitude = other.representativeLng ?: return null
    return haversineKm(latitude, longitude, otherLatitude, otherLongitude)
}

/**
 * [candidate] after the last canyon: as the topos say, else on foot when it is close, else by car.
 * Unchanged when it is already part of the outing or the outing is full.
 */
internal fun OutingChoices.withCanyonAdded(firstCanyonId: Int, candidate: CanyonCandidate): OutingChoices {
    val ids = listOf(firstCanyonId) + nextCanyons.map { it.canyonId }
    if (candidate.id in ids || ids.size >= OutingChoices.MAX_CANYONS) return this
    val link = CanyonLink.suggested(candidate.chain, candidate.distanceKm)
    return copy(nextCanyons = nextCanyons + NextCanyon(candidate.id, candidate.name, link))
}

/** [index] counts the canyons after the first one. */
internal fun OutingChoices.withoutNextCanyon(index: Int): OutingChoices =
    copy(nextCanyons = nextCanyons.filterIndexed { i, _ -> i != index })

internal fun OutingChoices.withNextCanyon(index: Int, change: (NextCanyon) -> NextCanyon): OutingChoices =
    copy(nextCanyons = nextCanyons.mapIndexed { i, canyon -> if (i == index) change(canyon) else canyon })

/** A step of the [canyon]-th canyon (0: the first) lengthened or shortened; 0 minutes brings back the computed time. */
internal fun OutingChoices.withAdjustment(canyon: Int, phase: OutingPhase, minutes: Int): OutingChoices {
    fun Map<OutingPhase, Int>.adjusted() = if (minutes == 0) this - phase else this + (phase to minutes)
    return if (canyon == 0) {
        copy(adjustments = adjustments.adjusted())
    } else {
        withNextCanyon(canyon - 1) { it.copy(adjustments = it.adjustments.adjusted()) }
    }
}

/**
 * The choices of an outing given another first canyon: the day, the group and the rest stay; what
 * was the previous canyon's (the canyons after it, the steps lengthened, its shuttle) goes.
 */
internal fun OutingChoices.forAnotherCanyon(): OutingChoices = copy(nextCanyons = emptyList(), adjustments = emptyMap(), withShuttle = null)

/** The canyons after the first one, with the drive from the end of the one before when they are reached by car. */
internal fun nextCanyonStates(
    first: CanyonDetail?,
    firstCanyonId: Int,
    next: List<NextCanyon>,
    details: Map<Int, CanyonDetail?>,
    chains: Map<Int, List<CanyonChain>>,
): List<NextCanyonState> {
    var previous = first
    var previousId = firstCanyonId
    return next.map { canyon ->
        val detail = details[canyon.canyonId]
        val from = previous?.let {
            it.geoPoints.firstOrNull { point -> point.type == GeoPointType.PARKING_AVAL }
                ?: it.meetingParking(false)
        }
        val to = detail?.meetingParking(false)
        val drive = if (from != null && to != null) {
            DriveTime.estimate(from.latitude, from.longitude, to.latitude, to.longitude)
        } else {
            null
        }
        val chain = chains[previousId]?.firstOrNull { it.toCanyonId == canyon.canyonId }
        previous = detail
        previousId = canyon.canyonId
        NextCanyonState(canyon, detail, drive, chain)
    }
}

/** The shuttle of the day, from what the sheets of the canyons ask; null when none asks for one. */
internal fun dayShuttle(canyons: List<Canyon?>): Shuttle? {
    val shuttles = canyons.mapNotNull { Shuttle.parse(it?.navette) }
    return shuttles.takeIf { it.isNotEmpty() }?.let { Shuttle(it.sumOf(Shuttle::distanceKm)) }
}

/** Where the cars go. With a shuttle, it joins the end of the [last] canyon to the start of the [first] one. */
internal fun outingMeetingParking(first: CanyonDetail?, last: CanyonDetail?, withShuttle: Boolean): GeoPoint? = if (withShuttle) {
    last?.geoPoints?.firstOrNull { it.type == GeoPointType.PARKING_AVAL } ?: first?.meetingParking(true)
} else {
    first?.meetingParking(false)
}

package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.normalizeForSearch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal val PARIS: ZoneId = ZoneId.of("Europe/Paris")
internal val DAY: LocalDate = LocalDate.of(2026, 7, 14)

internal fun detail(
    id: Int,
    vararg points: GeoPoint,
    approach: String? = "30min",
    descent: String? = "2h",
    back: String? = "1h",
    shuttle: String? = null,
) = CanyonDetail(
    canyon = Canyon(
        id = id, nom = "Canyon $id", nomComplet = "Canyon $id", pays = "France", commune = "Sigale", cotation = "v3a3II",
        url = "https://example.test/$id", tempsApproche = approach, tempsDescente = descent, tempsRetour = back, navette = shuttle,
    ),
    geoPoints = points.toList(),
)

internal fun point(type: GeoPointType, latitude: Double, longitude: Double = 6.9) =
    GeoPoint(canyonId = 0, type = type, latitude = latitude, longitude = longitude)

/** A canyon of the catalog; without [latitude], it has no position. */
internal fun catalogItem(id: Int, name: String, latitude: Double?) = CanyonSearchItem(
    id = id,
    nom = name,
    nomComplet = name,
    pays = "France",
    cotation = "v3a3II",
    cotationRating = CotationRating.parse("v3a3II"),
    representativeLat = latitude,
    representativeLng = latitude?.let { 6.9 },
    url = "https://example.test/$id",
    searchableText = name.normalizeForSearch(),
    normalizedNom = name.normalizeForSearch(),
    normalizedNomComplet = name.normalizeForSearch(),
)

internal fun planned(
    canyonId: Int = 42,
    choices: OutingChoices? = null,
    id: Long = 0,
    stayId: Long? = null,
    start: Instant? = null,
): PlannedOuting {
    val from = start ?: DAY.atTime(LocalTime.of(9, 0)).atZone(PARIS).toInstant()
    return PlannedOuting(canyonId, "Canyon $canyonId", from, from, from, choices = choices, stayId = stayId, id = id)
}

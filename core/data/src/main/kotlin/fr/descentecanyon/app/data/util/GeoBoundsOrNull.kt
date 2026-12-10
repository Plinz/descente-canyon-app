package fr.descentecanyon.app.data.util

import fr.descentecanyon.app.domain.model.GeoBounds

/** The box of these four stored values, or null when any of them is missing. */
internal fun geoBoundsOrNull(minLongitude: Double?, minLatitude: Double?, maxLongitude: Double?, maxLatitude: Double?): GeoBounds? {
    if (minLongitude == null || minLatitude == null || maxLongitude == null || maxLatitude == null) return null
    return GeoBounds(
        minLongitude = minLongitude,
        minLatitude = minLatitude,
        maxLongitude = maxLongitude,
        maxLatitude = maxLatitude,
    )
}

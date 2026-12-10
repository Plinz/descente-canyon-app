package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.data.local.catalog.entity.GeoPointEntity
import fr.descentecanyon.app.domain.model.GeoPointType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RepresentativePointSelector @Inject constructor() {

    fun bestMarkerPointOrNull(points: List<GeoPointEntity>): GeoPointEntity? = points.minByOrNull { point ->
        when (runCatching { GeoPointType.valueOf(point.type) }.getOrDefault(GeoPointType.UNKNOWN)) {
            GeoPointType.PARKING_AMONT -> 0
            GeoPointType.PARKING_AVAL -> 1
            GeoPointType.ENTREE -> 2
            GeoPointType.SORTIE -> 3
            GeoPointType.POINT_REMARQUABLE -> 4
            GeoPointType.ECHAPPATOIRE -> 5
            GeoPointType.UNKNOWN -> 6
        }
    }
}

package fr.descentecanyon.app.domain.usecase

import fr.descentecanyon.app.domain.model.timeZone
import fr.descentecanyon.app.domain.repository.CanyonRepository
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The time zones of canyons, to show the hours of an outing where it takes place: the screens that list
 * outings (home, outings, stays) have only the canyon ids, not the sheets.
 */
class ObserveCanyonZonesUseCase @Inject constructor(private val canyonRepository: CanyonRepository) {

    operator fun invoke(canyonIds: Collection<Int>): Flow<Map<Int, ZoneId>> {
        val wanted = canyonIds.toSet()
        return canyonRepository.observeSearchCatalog()
            .map { items ->
                buildMap { items.forEach { item -> if (item.id in wanted) item.timeZone()?.let { put(item.id, it) } } }
            }
            .distinctUntilChanged()
    }
}

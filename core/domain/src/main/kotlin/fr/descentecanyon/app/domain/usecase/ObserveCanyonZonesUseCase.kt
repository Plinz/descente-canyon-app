package fr.descentecanyon.app.domain.usecase

import fr.descentecanyon.app.domain.model.timeZone
import fr.descentecanyon.app.domain.repository.CanyonRepository
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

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
            // The catalog is long to read: the outings show at once meanwhile, in the phone's zone.
            .onStart { emit(emptyMap()) }
            .distinctUntilChanged()
    }
}

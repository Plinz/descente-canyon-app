package fr.descentecanyon.app.domain.repository

import fr.descentecanyon.app.domain.model.OfflineMapArea
import kotlinx.coroutines.flow.Flow

/**
 * Base map areas kept on the phone: the server's topo tiles around a canyon (its points and a few
 * kilometres around them), so the map still works without network in the canyon. Only with the
 * server's tiles: the online OpenTopoMap tiles may not be stored.
 */
interface OfflineMapRepository {
    /** Areas can be kept: the maps use the server's tiles. */
    fun observeAvailable(): Flow<Boolean>

    /** The areas on the phone, by name. */
    fun observeAreas(): Flow<List<OfflineMapArea>>

    /** Downloads the map around [canyonId] and keeps it until [delete]; an area kept for an outing is kept from now on. */
    suspend fun saveCanyon(canyonId: Int): Result<Unit>

    /** Downloads the areas of the canyons of the outings to come, and removes those kept for outings now over. */
    suspend fun syncOutingCanyons(canyonIds: Set<Int>)

    suspend fun delete(canyonId: Int)
}

package fr.descentecanyon.app.domain.repository

import fr.descentecanyon.app.domain.model.CanyonVigilance
import java.time.Duration
import kotlinx.coroutines.flow.Flow

/** Météo-France's vigilance bulletin, kept on the phone as last read. */
interface VigilanceRepository {
    /**
     * The vigilance of the departments the catchments of [canyonIds] reach, given again when a newer
     * bulletin is read. Null outside mainland France, and until a first bulletin is read.
     */
    fun observe(canyonIds: Collection<Int>): Flow<CanyonVigilance?>

    suspend fun get(canyonIds: Collection<Int>): CanyonVigilance?

    /** Asks for a newer bulletin when the last one was asked more than [maxAge] ago. A failure keeps the last one. */
    suspend fun refreshIfOlderThan(maxAge: Duration): Result<Unit>
}

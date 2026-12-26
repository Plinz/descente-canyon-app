package fr.descentecanyon.app.e2e.fakes

import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.repository.VigilanceRepository
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** No vigilance until a test gives one. */
@Singleton
class FakeVigilanceRepository @Inject constructor() : VigilanceRepository {
    val vigilance = MutableStateFlow<CanyonVigilance?>(null)

    override fun observe(canyonIds: Collection<Int>): Flow<CanyonVigilance?> = vigilance

    override suspend fun get(canyonIds: Collection<Int>): CanyonVigilance? = vigilance.value

    override suspend fun refreshIfOlderThan(maxAge: Duration): Result<Unit> = Result.success(Unit)
}

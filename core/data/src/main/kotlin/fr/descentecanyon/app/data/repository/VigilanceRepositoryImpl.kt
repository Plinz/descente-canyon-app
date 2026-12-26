package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.domain.coroutines.IoDispatcher
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.VigilanceRepository
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class VigilanceRepositoryImpl @Inject constructor(
    private val store: VigilanceStore,
    private val appServer: AppServerRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : VigilanceRepository {

    override fun observe(canyonIds: Collection<Int>): Flow<CanyonVigilance?> =
        store.revision.map { store.vigilance(canyonIds) }.distinctUntilChanged().flowOn(ioDispatcher)

    override suspend fun get(canyonIds: Collection<Int>): CanyonVigilance? = withContext(ioDispatcher) { store.vigilance(canyonIds) }

    override suspend fun refreshIfOlderThan(maxAge: Duration): Result<Unit> = appServer.refreshLiveIfOlderThan(maxAge)
}

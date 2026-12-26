package fr.descentecanyon.app.domain.usecase

import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class GetCanyonDebitPredictionsUseCase @Inject constructor(private val repository: DebitPredictionRepository) {
    suspend operator fun invoke(detail: CanyonDetail): Result<CanyonDebitPredictions> = repository.getPredictions(detail)

    /** Last estimate kept on the device, shown when the network is unavailable. */
    suspend fun cached(canyonId: Int): CanyonDebitPredictions? = repository.getCachedPredictions(canyonId)

    /** The estimates of [date] for several canyons, by canyon id. */
    fun ofDay(canyonIds: List<Int>, date: LocalDate): Flow<Map<Int, DailyDebitPrediction>> =
        repository.observeServerEstimates(canyonIds, date)

    /** Newer estimates or river flows were kept: [cached] gives them. */
    fun updates(): Flow<Unit> = repository.observeUpdates()
}

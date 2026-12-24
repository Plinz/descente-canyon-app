package fr.descentecanyon.app.domain.repository

import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DebitPredictionInfoSummary
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/**
 * The flow estimates of the canyons. The app's server computes them all and publishes them in one
 * file, kept on the phone: nothing is computed here.
 */
interface DebitPredictionRepository {
    /**
     * The estimate of the canyon of [detail], once the server's file was checked for a newer one
     * (at once when the page shows a report that the file did not know yet).
     */
    suspend fun getPredictions(detail: CanyonDetail): Result<CanyonDebitPredictions>

    /** The estimate of the canyon in the file kept on the phone, if it still covers today. */
    suspend fun getCachedPredictions(canyonId: Int): CanyonDebitPredictions?

    /** Emits each time newer estimates or river flows are kept on the phone, however long their download took. */
    fun observeUpdates(): Flow<Unit> = emptyFlow()

    /** Facts about the model (training data, main drivers, live check) for the explanation screen. */
    suspend fun getModelSummary(): Result<DebitPredictionInfoSummary>

    /** Estimates of several canyons for a list: from the kept file at once, then from a fresher one. */
    fun observeEstimates(canyonIds: List<Int>): Flow<Map<Int, CanyonDebitPredictions>> = flowOf(emptyMap())

    /**
     * The estimates of [date] for [canyonIds], by canyon id, read without building the whole
     * estimate of each canyon (any number of canyons): the kept file first, then a fresher one when
     * the check of the server brings it; empty without one covering [date].
     */
    fun observeServerEstimates(canyonIds: List<Int>, date: LocalDate): Flow<Map<Int, DailyDebitPrediction>> = flowOf(emptyMap())
}

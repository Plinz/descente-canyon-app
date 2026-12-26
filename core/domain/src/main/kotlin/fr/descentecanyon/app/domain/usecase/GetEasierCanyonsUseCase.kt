package fr.descentecanyon.app.domain.usecase

import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.NearbyCanyon
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.isEasierThan
import fr.descentecanyon.app.domain.model.nearestCanyons
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** A canyon to fall back on, with its flow [estimate] for the day and the last flow [report]ed there. */
data class EasierCanyon(val canyon: NearbyCanyon, val estimate: DailyDebitPrediction, val report: Debit?)

/**
 * The canyons to fall back on when a group doubts: around the one planned, not harder than it in any
 * part of the grade and easier in one at least, and whose flow is estimated correct or lower on the
 * day. Without an estimate of that day a canyon is left out: nothing says it would do any better.
 */
class GetEasierCanyonsUseCase @Inject constructor(
    private val canyonRepository: CanyonRepository,
    private val predictionRepository: DebitPredictionRepository,
    private val debitRepository: DebitRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(canyonId: Int, date: LocalDate): Flow<List<EasierCanyon>> = canyonRepository.observeSearchCatalog()
        .map { catalog -> easierAround(canyonId, catalog) }
        .distinctUntilChanged()
        .flatMapLatest { around ->
            val ids = around.map { it.summary.id }
            if (ids.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(
                    predictionRepository.observeServerEstimates(ids, date),
                    debitRepository.observeLatestKnownDebits(ids.toSet()),
                ) { estimates, reports ->
                    around.mapNotNull { canyon ->
                        estimates[canyon.summary.id]
                            ?.takeIf { it.isShownWithin(null, NiveauDebit.CORRECT) }
                            ?.let { EasierCanyon(canyon, it, reports[canyon.summary.id]) }
                    }.take(MAX_CANYONS)
                }
            }
        }

    private fun easierAround(canyonId: Int, catalog: List<CanyonSearchItem>): List<NearbyCanyon> {
        val planned = catalog.firstOrNull { it.id == canyonId } ?: return emptyList()
        val easier = catalog.filter { it.id == canyonId || (!it.isForbidden && it.cotationRating.isEasierThan(planned.cotationRating)) }
        return nearestCanyons(canyonId, easier, RADIUS_KM.toDouble(), MAX_CANDIDATES)
    }

    companion object {
        const val RADIUS_KM = 30
        const val MAX_CANYONS = 3
        private const val MAX_CANDIDATES = 60
    }
}

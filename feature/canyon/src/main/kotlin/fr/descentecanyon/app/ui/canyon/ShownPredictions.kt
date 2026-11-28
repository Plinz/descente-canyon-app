package fr.descentecanyon.app.ui.canyon

import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The estimate each canyon page shows, for the explanation screen opened from it: it tells what that
 * very estimate stands on (computed on the phone or by the server, fresh or kept offline).
 */
@Singleton
class ShownPredictions @Inject constructor() {
    private val byCanyon = ConcurrentHashMap<Int, CanyonDebitPredictions>()

    fun put(canyonId: Int, predictions: CanyonDebitPredictions) {
        byCanyon[canyonId] = predictions
    }

    fun get(canyonId: Int): CanyonDebitPredictions? = byCanyon[canyonId]
}

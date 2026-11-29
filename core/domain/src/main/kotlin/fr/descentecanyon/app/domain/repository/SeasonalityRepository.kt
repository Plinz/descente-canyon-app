package fr.descentecanyon.app.domain.repository

import fr.descentecanyon.app.domain.model.CanyonSeasonality

/** The months of every canyon computed in advance from the reports of the site, shipped in the app. */
interface SeasonalityRepository {
    /** The precomputed months of [canyonId], null for a canyon never reported descended. */
    suspend fun get(canyonId: Int): CanyonSeasonality?
}

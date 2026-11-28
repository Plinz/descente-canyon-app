package fr.descentecanyon.app.domain.repository

import fr.descentecanyon.app.domain.model.CanyonPhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface PhotoRepository {
    fun observePhotos(canyonId: Int): Flow<List<CanyonPhoto>>

    /** Refreshes the photo list from the site, unless it was refreshed less than [maxAgeMs] ago. */
    suspend fun refreshPhotos(canyonId: Int, maxAgeMs: Long = 0): Result<List<CanyonPhoto>>
    suspend fun downloadPhoto(photoId: Long): Result<String>
    suspend fun clearLocalPath(photoId: Long)
    suspend fun reconcileDeletedLocalPhotos(canyonId: Int)

    /** The photo the user put at the top of the canyon page (its URL), null for the app's choice. */
    fun observeChosenHeroPhoto(canyonId: Int): Flow<String?> = flowOf(null)

    /** Puts the photo of [url] at the top of the canyon page; null gives the choice back to the app. */
    suspend fun setChosenHeroPhoto(canyonId: Int, url: String?) {}
}

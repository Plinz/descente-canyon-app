package fr.descentecanyon.app.ui.outing

import androidx.compose.material.icons.filled.Place
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.repository.PlaceRepository
import fr.descentecanyon.app.domain.repository.PreferencesRepository
import fr.descentecanyon.app.ui.map.MapCameraState
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The places outings start from (home, campsites), and where the place editor opens its map. */
@HiltViewModel
class PlacesViewModel @Inject constructor(private val placeRepository: PlaceRepository, preferencesRepository: PreferencesRepository) :
    ViewModel() {

    /** Null until loaded. */
    val places: StateFlow<List<Place>?> = placeRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The last area seen on the map, for a new place. */
    val initialCamera: MapCameraState = newPlaceCamera(preferencesRepository)

    fun save(place: Place) {
        viewModelScope.launch { placeRepository.save(place) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { placeRepository.delete(id) }
    }

    companion object {
        const val PLACE_ZOOM = 13.0
        private const val COUNTRY_ZOOM = 5.0
        private const val FRANCE_LATITUDE = 46.5
        private const val FRANCE_LONGITUDE = 2.5
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Where the editor of a new place opens: the last area seen on the map, else France. */
        internal fun newPlaceCamera(preferencesRepository: PreferencesRepository): MapCameraState =
            preferencesRepository.getLastMapPosition()
                ?.let { MapCameraState(it.latitude, it.longitude, it.zoom.coerceAtLeast(PLACE_ZOOM - 2)) }
                ?: MapCameraState(FRANCE_LATITUDE, FRANCE_LONGITUDE, COUNTRY_ZOOM)
    }
}

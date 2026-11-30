package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.model.OfflineMapArea
import fr.descentecanyon.app.domain.repository.OfflineMapRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The offline map of the canyon shown on the map screen (Layers panel). */
@HiltViewModel
class CanyonOfflineMapViewModel @Inject constructor(private val offlineMaps: OfflineMapRepository) : ViewModel() {
    val available: StateFlow<Boolean> = offlineMaps.observeAvailable()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val areas: StateFlow<List<OfflineMapArea>> = offlineMaps.observeAreas()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun download(canyonId: Int) {
        viewModelScope.launch { offlineMaps.saveCanyon(canyonId) }
    }

    fun delete(canyonId: Int) {
        viewModelScope.launch { offlineMaps.delete(canyonId) }
    }
}

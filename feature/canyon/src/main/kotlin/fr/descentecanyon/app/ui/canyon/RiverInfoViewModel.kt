package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The river flow the canyon page showed, for the screen that explains how to read it. Without it
 * (the file no longer has it), the screen still explains the chart, not this river.
 */
@HiltViewModel
class RiverInfoViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val debitPredictionRepository: DebitPredictionRepository,
    private val shownPredictions: ShownPredictions,
) : ViewModel() {

    private val _river = MutableStateFlow<MeasuredRiverFlow?>(null)
    val river: StateFlow<MeasuredRiverFlow?> = _river.asStateFlow()

    init {
        val canyonId = savedStateHandle.get<Int>("canyonId") ?: 0
        if (canyonId > 0) {
            viewModelScope.launch {
                // The page's own estimate; after the process was killed, the one kept on the phone.
                val predictions = shownPredictions.get(canyonId) ?: debitPredictionRepository.getCachedPredictions(canyonId)
                _river.value = predictions?.measuredFlow?.takeIf { it.shownFlowM3s != null }
            }
        }
    }
}

package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.DebitPredictionInfoSummary
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.ui.common.UiText
import fr.descentecanyon.app.ui.common.toUiText
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DebitPredictionInfoUiState(
    val isLoading: Boolean = true,
    val summary: DebitPredictionInfoSummary? = null,
    val error: UiText? = null,
    /** The estimate of the canyon page the screen was opened from, to say what it stands on. */
    val canyonPredictions: CanyonDebitPredictions? = null,
)

@HiltViewModel
class DebitPredictionInfoViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val debitPredictionRepository: DebitPredictionRepository,
    private val shownPredictions: ShownPredictions,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DebitPredictionInfoUiState())
    val uiState: StateFlow<DebitPredictionInfoUiState> = _uiState.asStateFlow()

    init {
        val canyonId = savedStateHandle.get<Int>("canyonId") ?: 0
        if (canyonId > 0) {
            viewModelScope.launch {
                // The page's own estimate; after the process was killed, the one kept on the phone.
                val predictions = shownPredictions.get(canyonId) ?: debitPredictionRepository.getCachedPredictions(canyonId)
                _uiState.update { it.copy(canyonPredictions = predictions) }
            }
        }
        viewModelScope.launch {
            debitPredictionRepository.getModelSummary()
                .onSuccess { summary ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            summary = summary,
                            error = null,
                        )
                    }
                }
                .onFailure { throwable ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            summary = null,
                            error = throwable.toUiText(fallback = R.string.prediction_info_unavailable),
                        )
                    }
                }
        }
    }
}

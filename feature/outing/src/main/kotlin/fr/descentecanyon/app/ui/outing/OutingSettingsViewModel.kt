package fr.descentecanyon.app.ui.outing

import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.PersonalPace
import fr.descentecanyon.app.domain.repository.OutingPreferencesRepository
import fr.descentecanyon.app.domain.usecase.GetPersonalPaceUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OutingSettingsUiState(val settings: OutingSettings = OutingSettings.DEFAULT, val personalPace: PersonalPace? = null)

/** The coefficients and times that turn the sheet times into those of the user's group. */
@HiltViewModel
class OutingSettingsViewModel @Inject constructor(
    private val outingPreferencesRepository: OutingPreferencesRepository,
    getPersonalPaceUseCase: GetPersonalPaceUseCase,
) : ViewModel() {

    private val personalPace = MutableStateFlow<PersonalPace?>(null)

    val uiState: StateFlow<OutingSettingsUiState> = combine(outingPreferencesRepository.observeSettings(), personalPace) { settings, pace ->
        OutingSettingsUiState(settings, pace)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OutingSettingsUiState())

    init {
        viewModelScope.launch { personalPace.value = getPersonalPaceUseCase() }
    }

    fun update(change: (OutingSettings) -> OutingSettings) {
        val updated = change(uiState.value.settings).sanitized()
        viewModelScope.launch { outingPreferencesRepository.setSettings(updated) }
    }

    fun reset() {
        viewModelScope.launch { outingPreferencesRepository.setSettings(OutingSettings.DEFAULT) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

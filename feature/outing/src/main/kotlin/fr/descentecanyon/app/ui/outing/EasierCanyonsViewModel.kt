package fr.descentecanyon.app.ui.outing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.usecase.EasierCanyon
import fr.descentecanyon.app.domain.usecase.GetEasierCanyonsUseCase
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** The canyons to fall back on, read only once a doubt asks for them. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EasierCanyonsViewModel @Inject constructor(getEasierCanyons: GetEasierCanyonsUseCase) : ViewModel() {
    private val asked = MutableStateFlow<Pair<Int, LocalDate>?>(null)

    /** Null while they are read. */
    val canyons: StateFlow<List<EasierCanyon>?> = asked.filterNotNull()
        .flatMapLatest { (canyonId, date) ->
            getEasierCanyons(canyonId, date).map<List<EasierCanyon>, List<EasierCanyon>?> { it }.onStart { emit(null) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun load(canyonId: Int, date: LocalDate) {
        asked.value = canyonId to date
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

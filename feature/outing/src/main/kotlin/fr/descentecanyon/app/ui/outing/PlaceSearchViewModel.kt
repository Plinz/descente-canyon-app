package fr.descentecanyon.app.ui.outing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.model.FoundPlace
import fr.descentecanyon.app.domain.repository.PlaceSearchRepository
import fr.descentecanyon.app.ui.map.MapCameraState
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaceSearchUiState(
    val query: String = "",
    val results: List<FoundPlace> = emptyList(),
    /** The text [results] answer: the search of the text typed comes a moment later. */
    val searchedQuery: String = "",
    /** The last search got no answer (no network, service down). */
    val failed: Boolean = false,
) {
    val isLongEnough: Boolean get() = query.trim().length >= PlaceSearchViewModel.MIN_QUERY_LENGTH
    val isSearching: Boolean get() = isLongEnough && query != searchedQuery
}

/** Finds a place by its name or address while the user types, around the area seen on the map. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlaceSearchViewModel @Inject constructor(private val placeSearchRepository: PlaceSearchRepository) : ViewModel() {

    private data class Request(
        val text: String,
        val near: MapCameraState,
        val language: String,
        val now: Boolean = false,
        val id: Int = 0,
        val generation: Int = 0,
    )

    private val requests = MutableStateFlow<Request?>(null)

    /** Counts the clears: a search started before one answers a screen that is gone, its result is dropped. */
    private var generation = 0
    private val _uiState = MutableStateFlow(PlaceSearchUiState())
    val uiState: StateFlow<PlaceSearchUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            requests.filterNotNull()
                .debounce { if (it.now) 0L else SEARCH_DEBOUNCE_MS }
                .mapLatest { request -> request to search(request) }
                .collect { (request, result) ->
                    if (request.generation != generation) return@collect
                    _uiState.update {
                        it.copy(results = result.getOrDefault(emptyList()), searchedQuery = request.text, failed = result.isFailure)
                    }
                }
        }
    }

    /** The text goes to the state at once, the search waits for a pause in the typing. */
    fun updateQuery(value: String, near: MapCameraState, language: String) {
        _uiState.update { it.copy(query = value) }
        requests.value = Request(value, near, language, generation = generation)
    }

    /** The search key of the keyboard: no waiting, and a failed search is tried again. */
    fun searchNow(near: MapCameraState, language: String) {
        val state = _uiState.value
        if (!state.failed && state.searchedQuery == state.query) return
        requests.update { Request(state.query, near, language, now = true, id = (it?.id ?: 0) + 1, generation = generation) }
    }

    fun clear() {
        generation++
        requests.value = null
        _uiState.value = PlaceSearchUiState()
    }

    private suspend fun search(request: Request): Result<List<FoundPlace>> {
        if (request.text.trim().length < MIN_QUERY_LENGTH) return Result.success(emptyList())
        return placeSearchRepository.search(request.text, request.near.latitude, request.near.longitude, request.language)
    }

    companion object {
        const val MIN_QUERY_LENGTH = 3
        private const val SEARCH_DEBOUNCE_MS = 500L
    }
}

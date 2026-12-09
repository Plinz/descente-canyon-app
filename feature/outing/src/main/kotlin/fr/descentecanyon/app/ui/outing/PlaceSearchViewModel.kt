package fr.descentecanyon.app.ui.outing

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HolidayVillage
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.FoundPlace
import fr.descentecanyon.app.domain.model.FoundPlaceKind
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.repository.PlaceSearchRepository
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.location.hasLocationPermission
import fr.descentecanyon.app.ui.location.loadCurrentDeviceLocation
import fr.descentecanyon.app.ui.map.MapCameraState
import fr.descentecanyon.app.ui.map.MapFocusRequest
import fr.descentecanyon.app.ui.map.MapLibreView
import fr.descentecanyon.app.ui.test.TestTags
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

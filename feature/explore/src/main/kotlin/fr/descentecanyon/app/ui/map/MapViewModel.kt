package fr.descentecanyon.app.ui.map

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.MapPosition
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.model.ZoneCountry
import fr.descentecanyon.app.domain.model.toSummary
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.FavoritesRepository
import fr.descentecanyon.app.domain.repository.PreferencesRepository
import fr.descentecanyon.app.domain.usecase.SearchCanyonsUseCase
import fr.descentecanyon.app.domain.usecase.ToggleFavoriteUseCase
import fr.descentecanyon.app.perf.PerformanceTrace
import fr.descentecanyon.app.ui.common.UiText
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MapUiState(
    val mapCanyons: List<CanyonSummary> = emptyList(),
    val selectedCanyon: CanyonSummary? = null,
    val isSelectedCanyonFavorite: Boolean = false,
    val isLoading: Boolean = true,
    val error: UiText? = null,
    val transientMessage: UiText? = null,
    val hasLocationPermission: Boolean = false,
    val hasRequestedLocationPermission: Boolean = false,
    val isLocating: Boolean = false,
    val userLatitude: Double? = null,
    val userLongitude: Double? = null,
    val cameraState: MapCameraState? = null,
    /** The map was never moved: it opens on the mountains of the catalogue, then on the user once located. */
    val isFirstOpen: Boolean = false,
    val focusLocationRequestId: Int = 0,
    val criteria: SearchCriteria = SearchCriteria(),
    /** The criteria [mapCanyons] were found with: until they are, the previous search's canyons are shown. */
    val resultsCriteria: SearchCriteria? = null,
    val zones: List<ZoneCountry> = emptyList(),
    val totalResultsCount: Int = 0,
    /** Canyons of the user's logbook. */
    val descendedIds: Set<Int> = emptySet(),
    /** The flow estimates of [mapCanyons] for the day the list shows them, by canyon id. */
    val estimates: Map<Int, DailyDebitPrediction> = emptyMap(),
)

@HiltViewModel
class MapViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    searchCanyonsUseCase: SearchCanyonsUseCase,
    private val favoritesRepository: FavoritesRepository,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val preferencesRepository: PreferencesRepository,
    private val debitPredictionRepository: DebitPredictionRepository,
) : ViewModel() {

    /** The criteria of the search the map shows (Explorer's list and map share them); none until given. */
    private val criteriaFlow = MutableStateFlow<MapCriteria?>(null)

    /** The day of the estimates on the cards, given by the list; none until given. */
    private val estimateDateFlow = MutableStateFlow<LocalDate?>(null)

    // Back where the map was left, even after the app was closed, rather than on the whole world.
    private val savedCamera = loadCameraState(savedStateHandle) ?: preferencesRepository.getLastMapPosition()?.let {
        MapCameraState(latitude = it.latitude, longitude = it.longitude, zoom = it.zoom)
    }
    private val _uiState = MutableStateFlow(
        MapUiState(
            hasLocationPermission = savedStateHandle[MAP_HAS_LOCATION_PERMISSION_KEY] ?: false,
            hasRequestedLocationPermission = savedStateHandle[MAP_HAS_REQUESTED_LOCATION_PERMISSION_KEY] ?: false,
            userLatitude = savedStateHandle.get<Double>(MAP_USER_LATITUDE_KEY),
            userLongitude = savedStateHandle.get<Double>(MAP_USER_LONGITUDE_KEY),
            // Never moved: the Pyrenees to the Alps, where most canyons of the catalogue are, not the world.
            cameraState = savedCamera ?: FIRST_OPEN_CAMERA,
            isFirstOpen = savedCamera == null,
            focusLocationRequestId = savedStateHandle[MAP_FOCUS_LOCATION_REQUEST_ID_KEY] ?: 0,
        ),
    )
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()
    private var hasLoggedInitialCatalog = false
    private var favoriteCanyonIds = emptySet<Int>()
    private val restoredSelectedCanyonId = savedStateHandle.get<Int>(MAP_SELECTED_CANYON_ID_KEY)

    init {
        PerformanceTrace.start(MAP_INITIAL_TRACE_KEY, "map_initial_load")
        observeEstimates()
        viewModelScope.launch {
            favoritesRepository.getFavorites().collect { favorites ->
                favoriteCanyonIds = favorites.mapTo(mutableSetOf()) { it.id }
                _uiState.update { state ->
                    state.copy(isSelectedCanyonFavorite = state.selectedCanyon?.id?.let(favoriteCanyonIds::contains) == true)
                }
            }
        }
        viewModelScope.launch {
            searchCanyonsUseCase.observeCatalog()
                .combine(criteriaFlow.filterNotNull()) { catalog, (criteria, withoutForbidden, onlyCanyonIds) ->
                    val resultSet = searchCanyonsUseCase(catalog, criteria)
                    val matchingCanyons = (if (resultSet.isResultListDeferred) catalog else resultSet.results)
                        .filterNot { withoutForbidden && it.isForbidden }
                        .filter { onlyCanyonIds == null || it.id in onlyCanyonIds }
                    MapCatalogState(
                        mapCanyons = matchingCanyons.mapNotNull { item ->
                            item.takeIf { it.representativeLat != null && it.representativeLng != null }?.toSummary()
                        },
                        criteria = criteria,
                        zones = resultSet.zones,
                        totalResultsCount = if (onlyCanyonIds == null) resultSet.totalResultsCount else matchingCanyons.size,
                        catalogSize = catalog.size,
                        descendedIds = catalog.mapNotNullTo(mutableSetOf()) { item -> item.id.takeIf { item.isDescended } },
                    )
                }
                .catch { throwable ->
                    if (!hasLoggedInitialCatalog) {
                        hasLoggedInitialCatalog = true
                        PerformanceTrace.end(
                            key = MAP_INITIAL_TRACE_KEY,
                            outcome = "failed",
                            "error" to (throwable.message ?: throwable::class.simpleName),
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = UiText.res(R.string.map_load_error),
                        )
                    }
                }
                .collect { catalogState ->
                    val mappingStartedAt = monotonicNowMs()
                    PerformanceTrace.logEvent(
                        event = "map_catalog_compute",
                        "catalogSize" to catalogState.catalogSize,
                        "markerCount" to catalogState.mapCanyons.size,
                        "activeFilters" to catalogState.criteria.activeFilterCount(),
                        "durationMs" to (monotonicNowMs() - mappingStartedAt),
                    )
                    _uiState.update { state ->
                        val selectedCanyon = (state.selectedCanyon?.id ?: restoredSelectedCanyonId)?.let { selectedId ->
                            catalogState.mapCanyons.firstOrNull { canyon -> canyon.id == selectedId }
                        }
                        state.copy(
                            mapCanyons = catalogState.mapCanyons,
                            selectedCanyon = selectedCanyon,
                            isSelectedCanyonFavorite = selectedCanyon?.id?.let(favoriteCanyonIds::contains) == true,
                            isLoading = false,
                            criteria = catalogState.criteria,
                            resultsCriteria = catalogState.criteria,
                            zones = catalogState.zones,
                            totalResultsCount = catalogState.totalResultsCount,
                            descendedIds = catalogState.descendedIds,
                        )
                    }
                    if (!hasLoggedInitialCatalog) {
                        hasLoggedInitialCatalog = true
                        PerformanceTrace.end(
                            key = MAP_INITIAL_TRACE_KEY,
                            outcome = "ready",
                            "catalogSize" to catalogState.catalogSize,
                            "markerCount" to catalogState.mapCanyons.size,
                        )
                    }
                }
        }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(
                hasLocationPermission = granted,
                hasRequestedLocationPermission = true,
                error = null,
            )
        }
        savedStateHandle[MAP_HAS_LOCATION_PERMISSION_KEY] = granted
        savedStateHandle[MAP_HAS_REQUESTED_LOCATION_PERMISSION_KEY] = true
    }

    fun onLocationLookupStarted() {
        _uiState.update { it.copy(isLocating = true, error = null, transientMessage = null) }
    }

    fun focusAroundUser(latitude: Double, longitude: Double) {
        _uiState.update {
            it.copy(
                error = null,
                transientMessage = null,
                isLocating = false,
                userLatitude = latitude,
                userLongitude = longitude,
                focusLocationRequestId = it.focusLocationRequestId + 1,
            )
        }
        savedStateHandle[MAP_USER_LATITUDE_KEY] = latitude
        savedStateHandle[MAP_USER_LONGITUDE_KEY] = longitude
        savedStateHandle[MAP_FOCUS_LOCATION_REQUEST_ID_KEY] = _uiState.value.focusLocationRequestId
    }

    fun onCameraChanged(cameraState: MapCameraState) {
        _uiState.update { state ->
            if (state.cameraState.isSameAs(cameraState)) {
                state
            } else {
                state.copy(cameraState = cameraState)
            }
        }
        persistCameraState(cameraState)
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    /** The first opening tried to centre on the user: done, found or not. */
    fun onFirstOpenHandled() {
        _uiState.update { it.copy(isFirstOpen = false) }
    }

    /** No position at the first opening: the map stays on the mountains, without a message nobody asked for. */
    fun onFirstPositionUnavailable() {
        _uiState.update { it.copy(isLocating = false) }
    }

    fun onLocationUnavailable() {
        _uiState.update {
            it.copy(
                isLocating = false,
                transientMessage = UiText.res(R.string.location_recent_unavailable),
            )
        }
    }

    fun selectCanyon(canyonId: Int) {
        _uiState.update { state ->
            val selectedCanyon = state.mapCanyons.firstOrNull { it.id == canyonId }
            state.copy(
                selectedCanyon = selectedCanyon,
                isSelectedCanyonFavorite = selectedCanyon?.id?.let(favoriteCanyonIds::contains) == true,
            )
        }
        savedStateHandle[MAP_SELECTED_CANYON_ID_KEY] = canyonId
    }

    fun clearSelectedCanyon() {
        _uiState.update { it.copy(selectedCanyon = null, isSelectedCanyonFavorite = false) }
        savedStateHandle[MAP_SELECTED_CANYON_ID_KEY] = null
    }

    fun toggleSelectedCanyonFavorite() {
        val canyonId = _uiState.value.selectedCanyon?.id ?: return
        viewModelScope.launch {
            toggleFavoriteUseCase(canyonId)
        }
    }

    fun clearTransientMessage() {
        _uiState.update { it.copy(transientMessage = null) }
    }

    /**
     * Shows the canyons of the search [criteria] (its name, filters and the position its distances
     * start from); [withoutForbidden] leaves out the canyons that cannot be planned (a day of a stay),
     * [onlyCanyonIds] keeps only those the flow filter of the list kept.
     */
    fun setCriteria(criteria: SearchCriteria, withoutForbidden: Boolean = false, onlyCanyonIds: Set<Int>? = null) {
        criteriaFlow.value = MapCriteria(criteria, withoutForbidden, onlyCanyonIds)
        _uiState.update { it.copy(criteria = criteria, error = null) }
    }

    /** The day of the flow estimates the cards show, the list's; null for none (a day of a stay not estimated). */
    fun setEstimateDate(date: LocalDate?) {
        estimateDateFlow.value = date
    }

    /**
     * The estimates of every canyon on the map, read again when they change: the server's file covers
     * thousands of canyons in a few milliseconds, and the cards listed follow the map as it moves.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeEstimates() {
        viewModelScope.launch {
            val canyonIds = _uiState.map { state -> state.mapCanyons }.distinctUntilChanged().map { canyons -> canyons.map { it.id } }
            combine(canyonIds, estimateDateFlow) { ids, date -> ids to date }
                .flatMapLatest { (ids, date) ->
                    if (date == null || ids.isEmpty()) flowOf(emptyMap()) else debitPredictionRepository.observeServerEstimates(ids, date)
                }
                .collect { estimates -> _uiState.update { it.copy(estimates = estimates) } }
        }
    }

    /**
     * The name whose canyons the map last moved to show, kept with the screen: the map opened again on
     * it does not leave where the user moved it.
     */
    val framedSearchName: String?
        get() = savedStateHandle[MAP_FRAMED_SEARCH_NAME_KEY]

    fun onSearchFramed(name: String?) {
        savedStateHandle[MAP_FRAMED_SEARCH_NAME_KEY] = name
    }

    /** A position found elsewhere (the list): shown on the map, which does not move to it. */
    fun onKnownUserLocation(latitude: Double, longitude: Double) {
        if (_uiState.value.userLatitude == latitude && _uiState.value.userLongitude == longitude) return
        _uiState.update { it.copy(userLatitude = latitude, userLongitude = longitude) }
        savedStateHandle[MAP_USER_LATITUDE_KEY] = latitude
        savedStateHandle[MAP_USER_LONGITUDE_KEY] = longitude
    }

    private fun persistCameraState(cameraState: MapCameraState) {
        savedStateHandle[MAP_CAMERA_LATITUDE_KEY] = cameraState.latitude
        savedStateHandle[MAP_CAMERA_LONGITUDE_KEY] = cameraState.longitude
        savedStateHandle[MAP_CAMERA_ZOOM_KEY] = cameraState.zoom
        preferencesRepository.setLastMapPosition(MapPosition(cameraState.latitude, cameraState.longitude, cameraState.zoom))
    }
}

private data class MapCriteria(val criteria: SearchCriteria, val withoutForbidden: Boolean, val onlyCanyonIds: Set<Int>?)

private data class MapCatalogState(
    val mapCanyons: List<CanyonSummary>,
    val criteria: SearchCriteria,
    val zones: List<ZoneCountry>,
    val totalResultsCount: Int,
    val catalogSize: Int,
    val descendedIds: Set<Int>,
)

private const val MAP_INITIAL_TRACE_KEY = "screen.map.initial"
private const val MAP_HAS_LOCATION_PERMISSION_KEY = "map_has_location_permission"
private const val MAP_HAS_REQUESTED_LOCATION_PERMISSION_KEY = "map_has_requested_location_permission"
private const val MAP_USER_LATITUDE_KEY = "map_user_latitude"
private const val MAP_USER_LONGITUDE_KEY = "map_user_longitude"
private const val MAP_CAMERA_LATITUDE_KEY = "map_camera_latitude"
private const val MAP_CAMERA_LONGITUDE_KEY = "map_camera_longitude"
private const val MAP_CAMERA_ZOOM_KEY = "map_camera_zoom"
private const val MAP_SELECTED_CANYON_ID_KEY = "map_selected_canyon_id"
private const val MAP_FOCUS_LOCATION_REQUEST_ID_KEY = "map_focus_location_request_id"
private const val MAP_FRAMED_SEARCH_NAME_KEY = "map_framed_search_name"

private fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000

private fun loadCameraState(savedStateHandle: SavedStateHandle): MapCameraState? {
    val latitude = savedStateHandle.get<Double>(MAP_CAMERA_LATITUDE_KEY) ?: return null
    val longitude = savedStateHandle.get<Double>(MAP_CAMERA_LONGITUDE_KEY) ?: return null
    val zoom = savedStateHandle.get<Double>(MAP_CAMERA_ZOOM_KEY) ?: return null
    return MapCameraState(latitude = latitude, longitude = longitude, zoom = zoom)
}

private fun MapCameraState?.isSameAs(other: MapCameraState): Boolean {
    if (this == null) return false
    return abs(latitude - other.latitude) < 0.000001 &&
        abs(longitude - other.longitude) < 0.000001 &&
        abs(zoom - other.zoom) < 0.01
}

/** First view of a map never moved: from the Pyrenees to the Alps, where most canyons of the catalogue are. */
internal val FIRST_OPEN_CAMERA = MapCameraState(latitude = 44.5, longitude = 3.5, zoom = 4.6)

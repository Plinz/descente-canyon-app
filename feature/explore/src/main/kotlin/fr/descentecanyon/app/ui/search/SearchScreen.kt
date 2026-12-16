package fr.descentecanyon.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.model.SearchSortField
import fr.descentecanyon.app.perf.PerformanceTrace
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.ShowResultsFromTop
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.map.ExploreMap
import fr.descentecanyon.app.ui.onboarding.DcHint

/**
 * Explorer: the canyons of the catalog by name, filters and sort, as a list or on a map that share
 * them. Also the search of a canyon for a day of a stay, around its place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onCanyonClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Opened for a day of a stay: back to it. */
    onBackClick: () -> Unit = {},
    /** A name found nowhere: proposing the canyon, with this name. */
    onProposeCanyon: ((String) -> Unit)? = null,
    /** Opened on its map (launcher shortcut, home): shown once, then [onOpenMapHandled]. */
    openMapRequested: Boolean = false,
    onOpenMapHandled: () -> Unit = {},
    /** Opened from the search bar of the home screen: the list, its field focused with the keyboard up, then [onFocusQueryHandled]. */
    focusQueryRequested: Boolean = false,
    onFocusQueryHandled: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val stayPick by viewModel.stayPick.collectAsStateWithLifecycle()
    val estimates by viewModel.estimates.collectAsStateWithLifecycle()
    val estimateDay by viewModel.estimateDay.collectAsStateWithLifecycle()
    val estimatesPending by viewModel.estimatesPending.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var showFiltersSheet by rememberSaveable { mutableStateOf(false) }
    var showSortMenu by rememberSaveable { mutableStateOf(false) }
    // Not saved: after a rotation or a return to the screen the keyboard does not come back by itself.
    var pendingQueryFocus by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        PerformanceTrace.logEvent("search_screen_visible")
    }

    val location = rememberSearchLocation(viewModel, knownLatitude = uiState.userLatitude)

    LaunchedEffect(openMapRequested) {
        if (openMapRequested) {
            viewModel.onResultViewModeChanged(SearchResultViewMode.MAP)
            onOpenMapHandled()
        }
    }

    LaunchedEffect(focusQueryRequested) {
        if (focusQueryRequested) {
            // The field is on the list only: left on the map, Explorer comes back to the list.
            viewModel.onResultViewModeChanged(SearchResultViewMode.LIST)
            pendingQueryFocus = true
            onFocusQueryHandled()
        }
    }

    val shownEstimates = estimates
    val criteria = uiState.criteria
    val flowFilter = criteria.hasPredictedFlowFilter
    val listedResults =
        remember(uiState.results, criteria, shownEstimates) { flowFilteredResults(uiState.results, criteria, shownEstimates) }
    // Other results asked for start at the top: a name, filters or a sort (counted by the view model), another flow
    // range or day for it. Here and not with the list, which the map or an empty result replaces.
    listState.ShowResultsFromTop(
        items = listedResults,
        resetKey = Triple(
            uiState.scrollResetRequestId,
            criteria.predictedFlowMin to criteria.predictedFlowMax,
            shownEstimates?.date?.takeIf { flowFilter },
        ),
    )

    val modeToggle: @Composable () -> Unit = {
        val toggle = @Composable { ExploreModeToggle(mode = uiState.resultViewMode, onModeSelected = viewModel::onResultViewModeChanged) }
        if (viewModel.isPick) {
            toggle()
        } else {
            DcHint(
                hint = Hint.EXPLORE_MODE,
                title = stringResource(R.string.hint_explore_mode_title),
                text = stringResource(R.string.hint_explore_mode_body),
            ) { toggle() }
        }
    }

    Column(modifier = modifier.fillMaxSize().background(LocalDcColors.current.backgroundBase)) {
        // A canyon chosen (a day of a stay, an outing): a screen of its own, with a way back; else the tab, under the status bar.
        if (viewModel.isPick) {
            CompactAppBar(
                title = stringResource(
                    when {
                        viewModel.isOutingPick -> R.string.outings_new_outing
                        (stayPick?.outingId ?: 0) > 0 -> R.string.stay_outing_change
                        else -> R.string.stay_choose_canyon
                    },
                ),
                navigation = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        }
        if (uiState.resultViewMode == SearchResultViewMode.MAP) {
            ExploreMap(
                criteria = uiState.criteria,
                // The map keeps the canyons of the list whose flow estimate fits.
                onlyCanyonIds = if (flowFilter) remember(listedResults) { listedResults.mapTo(HashSet()) { it.id } } else null,
                // The cards of the map show the estimates of the list's day.
                estimateDate = estimateDay.date.takeIf { estimateDay.isEstimated },
                onOpenFilters = { showFiltersSheet = true },
                onClearFilters = viewModel::clearAllFilters,
                onClearQuery = viewModel::clearQuery,
                onCanyonClick = onCanyonClick,
                modeToggle = modeToggle,
                contentPadding = contentPadding,
                asTab = !viewModel.isPick,
                withoutForbidden = viewModel.isStayPick,
                // For a stay, the map shows and centres on its place; else the position found by the list.
                knownLatitude = uiState.userLatitude,
                knownLongitude = uiState.userLongitude,
                focusKnownLocation = viewModel.isStayPick,
                // The distances of a stay start from its place, never from the user.
                onUserLocated = if (viewModel.isStayPick) ({ _, _ -> }) else viewModel::onUserLocationUpdated,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            SearchListPane(
                uiState = uiState,
                stayPick = stayPick,
                estimates = shownEstimates,
                estimateDay = estimateDay,
                estimatesPending = estimatesPending,
                listedResults = listedResults,
                listState = listState,
                activeFilters = buildActiveFilterActions(uiState, viewModel),
                underStatusBar = !viewModel.isPick,
                modeToggle = modeToggle,
                focusQuery = pendingQueryFocus,
                onQueryFocused = { pendingQueryFocus = false },
                onOpenFilters = { showFiltersSheet = true },
                onOpenSort = { showSortMenu = true },
                onCanyonClick = onCanyonClick,
                onProposeCanyon = onProposeCanyon,
                // For a stay, distances are from its place: there is no "around me".
                onAroundMe = if (viewModel.isStayPick) null else ({ location.request(true) }),
                actions = SearchListActions(
                    onQueryChanged = viewModel::onQueryChanged,
                    onClearQuery = viewModel::clearQuery,
                    onClearAllFilters = viewModel::clearAllFilters,
                    onClearPredictedFlow = viewModel::clearPredictedFlow,
                    onClearRecentCanyons = viewModel::clearRecentCanyons,
                    onSelectEstimateDay = viewModel::selectEstimateDay,
                    onZoneSelected = { country, subdivision ->
                        viewModel.onCriteriaChanged(uiState.criteria.copy(selectedCountry = country, selectedDepartment = subdivision))
                    },
                ),
                contentPadding = contentPadding,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }

    if (showFiltersSheet) {
        SearchFiltersSheet(
            uiState = SearchFiltersSheetState(
                criteria = uiState.criteria,
                zones = uiState.zones,
                totalResultsCount = if (flowFilter) listedResults.size else uiState.totalResultsCount,
                estimateDay = estimateDay,
            ),
            onDismiss = { showFiltersSheet = false },
            onCriteriaChanged = viewModel::onCriteriaChanged,
            onEstimateDaySelected = viewModel::selectEstimateDay,
            onClearAll = viewModel::clearAllFilters,
        )
    }

    if (showSortMenu) {
        SearchSort(uiState.criteria, viewModel, location, onDismiss = { showSortMenu = false })
    }
}

/** The sort sheet. Sorting by distance asks for the position first, except for a stay: its distances start from its place. */
@Composable
private fun SearchSort(criteria: SearchCriteria, viewModel: SearchViewModel, location: SearchLocation, onDismiss: () -> Unit) {
    SearchSortSheet(
        field = criteria.sortField,
        direction = criteria.sortDirection,
        onFieldSelected = { field ->
            if (field == SearchSortField.DISTANCE && !viewModel.isStayPick) {
                location.request(true)
            } else {
                location.cancelDistanceSort()
                viewModel.onSortSelected(field)
            }
        },
        onDirectionSelected = viewModel::onSortDirectionSelected,
        onDismiss = onDismiss,
    )
}

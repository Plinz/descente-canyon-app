package fr.descentecanyon.app.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.perf.PerformanceTrace
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.components.CanyonSummaryCard
import fr.descentecanyon.app.ui.components.CanyonSummaryCardVariant
import fr.descentecanyon.app.ui.components.ShowResultsFromTop
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import java.time.LocalDate
import kotlin.math.roundToInt
import org.maplibre.android.geometry.LatLngBounds

/** Height of the controls over the map: the list/map switch, then the filters and the position. */
private val MAP_CONTROLS_HEIGHT = 128.dp

/**
 * The map of Explorer: the canyons of the search [criteria] (shared with the list), the canyons
 * visible listed in a sheet, the canyon tapped shown in a card. [modeToggle] goes back to the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreMap(
    criteria: SearchCriteria,
    onOpenFilters: () -> Unit,
    onClearFilters: () -> Unit,
    onClearQuery: () -> Unit,
    onCanyonClick: (Int) -> Unit,
    modeToggle: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    /** The Explorer tab: under the status bar, over the bottom bar. Else under an app bar (a day of a stay). */
    asTab: Boolean = true,
    /** Leaves out the canyons that cannot be planned (a day of a stay). */
    withoutForbidden: Boolean = false,
    /** A position known from the list, shown on the map; with [focusKnownLocation], the map moves to it (the place of a stay). */
    knownLatitude: Double? = null,
    knownLongitude: Double? = null,
    focusKnownLocation: Boolean = false,
    /** The user's position found from the map, for the distances of the list. */
    onUserLocated: (Double, Double) -> Unit = { _, _ -> },
    /** With a flow filter, the canyons of the list whose estimate fits it: the list filters, the map follows. */
    onlyCanyonIds: Set<Int>? = null,
    /** The day of the flow estimates shown on the canyons' cards, the list's; null for none (a stay's day not estimated). */
    estimateDate: LocalDate? = null,
    viewModel: MapViewModel = hiltViewModel(),
) {
    ExploreMapInputs(viewModel, criteria, withoutForbidden, onlyCanyonIds, estimateDate)
    ExploreMapKnownLocation(viewModel, knownLatitude, knownLongitude, focusKnownLocation)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val dcColors = LocalDcColors.current
    val initialFocusLocationRequestId = remember { uiState.focusLocationRequestId }
    val bottomSheetState = rememberStandardBottomSheetState()
    val bottomSheetScaffoldState = rememberBottomSheetScaffoldState(
        bottomSheetState = bottomSheetState,
    )
    val insets = rememberExploreMapInsets(asTab, contentPadding)
    val compassTopMargin = insets.top + MAP_CONTROLS_HEIGHT + if (criteria.query.isNotBlank()) 44.dp else 0.dp
    var visibleBounds by remember { mutableStateOf<LatLngBounds?>(null) }
    // The map's size, and where the controls over it end (the switch, the filters, the name searched), in pixels.
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    var controlsBottomPx by remember { mutableIntStateOf(0) }
    val boundsRequest = searchFramingRequest(
        viewModel = viewModel,
        canyons = uiState.mapCanyons,
        resultsCriteria = uiState.resultsCriteria,
        visibleBounds = { visibleBounds },
        mapSize = { mapSize },
        controlsBottomPx = { controlsBottomPx },
        bottomNavigationInset = insets.bottomNavigation,
    )
    val visibleCanyons = remember(uiState.mapCanyons, visibleBounds) {
        visibleBounds?.let { bounds ->
            uiState.mapCanyons.filter { canyon -> canyon.isWithin(bounds) }
        } ?: uiState.mapCanyons
    }
    // The list of the sheet: from its top for other filters or another name, and once opened again after the map
    // moved under it; open, at its top it stays there while the map settles.
    val resultsListState = rememberLazyListState()
    resultsListState.ShowResultsFromTop(
        items = visibleCanyons,
        resetKey = criteria.copy(userLatitude = null, userLongitude = null),
        alwaysFromTop = bottomSheetState.currentValue != SheetValue.Expanded,
    )

    LaunchedEffect(Unit) {
        PerformanceTrace.logEvent("map_screen_visible")
    }

    val focusAroundUser = rememberExploreMapLocation(
        viewModel = viewModel,
        isFirstOpen = uiState.isFirstOpen,
        focusKnownLocation = focusKnownLocation,
        openedOnSearch = criteria.isNarrowed(),
        onUserLocated = onUserLocated,
    )

    LaunchedEffect(uiState.transientMessage) {
        uiState.transientMessage?.let { message ->
            snackbarHostState.showSnackbar(message.asString(context))
            viewModel.clearTransientMessage()
        }
    }

    LaunchedEffect(bottomSheetState.currentValue) {
        if (bottomSheetState.currentValue == SheetValue.Expanded) {
            viewModel.clearSelectedCanyon()
        }
    }

    BottomSheetScaffold(
        sheetContent = {
            MapResultsSheet(
                isLoading = uiState.isLoading,
                visibleCanyons = visibleCanyons,
                estimates = uiState.estimates,
                listState = resultsListState,
                isExpanded = bottomSheetState.currentValue == SheetValue.Expanded,
                hasActiveFilters = uiState.criteria.activeFilterCount() > 0,
                bottomContentPadding = insets.bottomNavigation,
                onClearFilters = onClearFilters,
                onCanyonClick = onCanyonClick,
            )
        },
        scaffoldState = bottomSheetScaffoldState,
        modifier = modifier
            .fillMaxSize(),
        sheetPeekHeight = MAP_RESULTS_SHEET_PEEK_HEIGHT + insets.bottomNavigation,
        sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        sheetContainerColor = dcColors.surfaceOverlay,
        sheetContentColor = dcColors.textPrimary,
        sheetDragHandle = null,
        containerColor = dcColors.backgroundBase,
    ) {
        Box(modifier = Modifier.fillMaxSize().onSizeChanged { mapSize = it }) {
            val contentWidth = rememberDcContentWidth()
            val screenHorizontalPadding = rememberDcScreenHorizontalPadding()
            if (insets.ready) {
                MapLibreView(
                    markers = uiState.mapCanyons,
                    userLatitude = uiState.userLatitude,
                    userLongitude = uiState.userLongitude,
                    onMarkerClick = viewModel::selectCanyon,
                    onMapInteraction = viewModel::clearSelectedCanyon,
                    onVisibleBoundsChanged = { bounds -> visibleBounds = bounds },
                    onCameraChanged = viewModel::onCameraChanged,
                    compassTopMargin = compassTopMargin,
                    compassEndMargin = insets.controlsEnd,
                    compassFadeFacingNorth = false,
                    // The results sheet covers the bottom of the map.
                    attributionTopMargin = compassTopMargin,
                    persistedCameraState = uiState.cameraState,
                    boundsRequest = boundsRequest,
                    focusLocationRequestId = uiState.focusLocationRequestId.takeUnless {
                        it == initialFocusLocationRequestId
                    } ?: 0,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            MapTopControls(
                criteria = criteria,
                totalResultsCount = uiState.totalResultsCount,
                isLocating = uiState.isLocating,
                modeToggle = modeToggle,
                onOpenFilters = onOpenFilters,
                onClearFilters = onClearFilters,
                onClearQuery = onClearQuery,
                onLocate = focusAroundUser,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = insets.top)
                    .width(contentWidth)
                    .padding(
                        start = screenHorizontalPadding,
                        top = 12.dp,
                        end = insets.controlsEnd,
                        bottom = 12.dp,
                    )
                    // The bottom of the last control, in the map's pixels: the canyons are framed below it.
                    .onGloballyPositioned { coordinates -> controlsBottomPx = coordinates.boundsInParent().bottom.roundToInt() },
            )

            SelectedCanyonCard(
                uiState = uiState,
                viewModel = viewModel,
                onCanyonClick = onCanyonClick,
                contentWidth = contentWidth,
                bottomNavigationInset = insets.bottomNavigation,
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = insets.top)
                    .width(contentWidth)
                    .padding(
                        start = screenHorizontalPadding,
                        top = MAP_CONTROLS_HEIGHT,
                        end = screenHorizontalPadding,
                    ),
            )
        }
    }
}

/** Gives the map what the list searches: the criteria, the canyons kept and the day of the estimates. */
@Composable
private fun ExploreMapInputs(
    viewModel: MapViewModel,
    criteria: SearchCriteria,
    withoutForbidden: Boolean,
    onlyCanyonIds: Set<Int>?,
    estimateDate: LocalDate?,
) {
    LaunchedEffect(criteria, withoutForbidden, onlyCanyonIds) { viewModel.setCriteria(criteria, withoutForbidden, onlyCanyonIds) }
    LaunchedEffect(estimateDate) { viewModel.setEstimateDate(estimateDate) }
}

/** The position the list knows: shown on the map, or, for a stay, its place the map moves to. */
@Composable
private fun ExploreMapKnownLocation(
    viewModel: MapViewModel,
    knownLatitude: Double?,
    knownLongitude: Double?,
    focusKnownLocation: Boolean,
) {
    LaunchedEffect(knownLatitude, knownLongitude, focusKnownLocation) {
        if (knownLatitude == null || knownLongitude == null) return@LaunchedEffect
        if (focusKnownLocation) {
            viewModel.focusAroundUser(knownLatitude, knownLongitude)
        } else {
            viewModel.onKnownUserLocation(knownLatitude, knownLongitude)
        }
    }
}

/** The card of the canyon tapped on the map, above the results sheet. */
@Composable
private fun BoxScope.SelectedCanyonCard(
    uiState: MapUiState,
    viewModel: MapViewModel,
    onCanyonClick: (Int) -> Unit,
    contentWidth: Dp,
    bottomNavigationInset: Dp,
) {
    val horizontalPadding = rememberDcScreenHorizontalPadding()
    val haptics = LocalHapticFeedback.current
    uiState.selectedCanyon?.let { canyon ->
        CanyonSummaryCard(
            canyon = canyon,
            onClick = { onCanyonClick(canyon.id) },
            variant = CanyonSummaryCardVariant.MapSheet,
            isFavorite = uiState.isSelectedCanyonFavorite,
            onFavoriteClick = {
                haptics.performHapticFeedback(
                    if (uiState.isSelectedCanyonFavorite) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn,
                )
                viewModel.toggleSelectedCanyonFavorite()
            },
            isDescended = canyon.id in uiState.descendedIds,
            estimate = uiState.estimates[canyon.id],
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .width(contentWidth)
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    bottom = MAP_RESULTS_SHEET_PEEK_HEIGHT + bottomNavigationInset + 12.dp,
                )
                .alpha(0.94f),
        )
    }
}

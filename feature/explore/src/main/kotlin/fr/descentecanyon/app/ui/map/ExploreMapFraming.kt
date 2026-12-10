package fr.descentecanyon.app.ui.map

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.model.normalizeForSearch
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.maplibre.android.geometry.LatLngBounds

internal val MAP_RESULTS_SHEET_PEEK_HEIGHT = 72.dp
private val MAP_BOTTOM_NAVIGATION_CONTENT_HEIGHT = 80.dp

/** Room kept around the canyons a search frames, from the controls above and below and from the sides. */
private val MAP_FIT_MARGIN = 24.dp
private val MAP_FIT_SIDE_MARGIN = 32.dp

/** How long the map waits for the system insets when the window has no status bar. */
private const val MAP_INSETS_WAIT_MS = 300L

/** What the system bars and the bottom bar of the app take of the map. */
internal class ExploreMapInsets(
    val top: Dp,
    /** Under the results sheet. */
    val bottomNavigation: Dp,
    /** The margin of the controls at the right, clear of a side navigation bar. */
    val controlsEnd: Dp,
    /** The map is created once the insets are known: its native compass reads them then. */
    val ready: Boolean,
)

@Composable
internal fun rememberExploreMapInsets(asTab: Boolean, contentPadding: PaddingValues): ExploreMapInsets {
    val navigationBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomNavigationInset = if (asTab) {
        maxOf(contentPadding.calculateBottomPadding(), MAP_BOTTOM_NAVIGATION_CONTENT_HEIGHT + navigationBarBottom)
    } else {
        navigationBarBottom
    }
    val statusBarPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBarEndPadding =
        WindowInsets.navigationBars.asPaddingValues().calculateRightPadding(LocalLayoutDirection.current)
    // MapLibre must receive system insets before its native compass is created. They all arrive in one pass, so the
    // status bar says they are there. Never wait for a navigation bar on the side: a tablet, or a phone using
    // gestures, keeps it at the bottom in landscape, and the map would never show. A window without a status bar
    // (split screen, desktop window) waits a moment instead.
    var mapInsetsWaitOver by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(MAP_INSETS_WAIT_MS)
        mapInsetsWaitOver = true
    }
    return ExploreMapInsets(
        top = if (asTab) statusBarPadding else 0.dp,
        bottomNavigation = bottomNavigationInset,
        controlsEnd = rememberDcScreenHorizontalPadding() + navigationBarEndPadding,
        ready = statusBarPadding > 0.dp || mapInsetsWaitOver,
    )
}

/**
 * A new name searched: the map moves to show all its canyons. Filters changed, or the map opened
 * again on the same name: it moves only when none of them is in sight. Clear of the controls both ways.
 * [visibleBounds], [mapSize] and [controlsBottomPx] read what the map and its controls take, as it comes.
 */
@Composable
internal fun searchFramingRequest(
    viewModel: MapViewModel,
    canyons: List<CanyonSummary>,
    resultsCriteria: SearchCriteria?,
    visibleBounds: () -> LatLngBounds?,
    mapSize: () -> IntSize,
    controlsBottomPx: () -> Int,
    bottomNavigationInset: Dp,
): MapBoundsRequest? {
    val density = LocalDensity.current
    var boundsRequest by remember { mutableStateOf<MapBoundsRequest?>(null) }
    LaunchedEffect(canyons, resultsCriteria) {
        val results = resultsCriteria ?: return@LaunchedEffect
        val name = results.searchName()
        // No name any more: searching the same one later is a new search.
        if (name == null) viewModel.onSearchFramed(null)
        if (!results.isNarrowed()) return@LaunchedEffect
        val points = canyons.mapNotNull { canyon -> canyon.latitude?.let { lat -> canyon.longitude?.let { lat to it } } }
        if (points.isEmpty()) return@LaunchedEffect
        val bounds = snapshotFlow { visibleBounds() }.filterNotNull().first()
        val controlsBottom = snapshotFlow { controlsBottomPx() }.first { it > 0 }
        val paddingTop = controlsBottom + with(density) { MAP_FIT_MARGIN.roundToPx() }
        val paddingBottom = with(density) { (MAP_RESULTS_SHEET_PEEK_HEIGHT + bottomNavigationInset + MAP_FIT_MARGIN).roundToPx() }
        val paddingSides = with(density) { MAP_FIT_SIDE_MARGIN.roundToPx() }
        if (name == null || name == viewModel.framedSearchName) {
            val clear = clearPartOf(bounds, mapSize().width, mapSize().height, paddingTop, paddingBottom, paddingSides)
            if (canyons.any { it.isWithin(clear) }) return@LaunchedEffect
        }
        boundsRequest = MapBoundsRequest(
            id = (boundsRequest?.id ?: 0) + 1,
            south = points.minOf { it.first },
            west = points.minOf { it.second },
            north = points.maxOf { it.first },
            east = points.maxOf { it.second },
            paddingTop = paddingTop,
            paddingBottom = paddingBottom,
            paddingSides = paddingSides,
        )
        viewModel.onSearchFramed(name)
    }
    return boundsRequest
}

internal fun SearchCriteria.isNarrowed(): Boolean = query.isNotBlank() || activeFilterCount() > 0

/** The name searched, as the search compares it, when long enough to narrow the catalogue. */
private fun SearchCriteria.searchName(): String? = query.normalizeForSearch().takeIf { it.length >= 2 }

internal fun CanyonSummary.isWithin(bounds: LatLngBounds): Boolean {
    val lat = latitude ?: return false
    val lon = longitude ?: return false
    val latInRange = lat in bounds.latitudeSouth..bounds.latitudeNorth
    val lonInRange = if (bounds.longitudeWest <= bounds.longitudeEast) {
        lon in bounds.longitudeWest..bounds.longitudeEast
    } else {
        lon >= bounds.longitudeWest || lon <= bounds.longitudeEast
    }
    return latInRange && lonInRange
}

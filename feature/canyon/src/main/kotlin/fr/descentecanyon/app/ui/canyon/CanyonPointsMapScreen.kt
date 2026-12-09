package fr.descentecanyon.app.ui.canyon

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CommunityTrack
import fr.descentecanyon.app.domain.model.CommunityTracks
import fr.descentecanyon.app.domain.model.GeoBounds
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.TrackStanding
import fr.descentecanyon.app.domain.model.haversineKm
import fr.descentecanyon.app.ui.common.LocalAppLinks
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.common.shareText
import fr.descentecanyon.app.ui.map.MapBoundsRequest
import fr.descentecanyon.app.ui.map.MapCameraState
import fr.descentecanyon.app.ui.map.MapFitPadding
import fr.descentecanyon.app.ui.map.MapFocusRequest
import fr.descentecanyon.app.ui.map.MapLibreView
import fr.descentecanyon.app.ui.map.MapPoint
import fr.descentecanyon.app.ui.map.MapScaleBar
import fr.descentecanyon.app.ui.map.UserTrackingMode
import fr.descentecanyon.app.ui.map.toMapTrackLine
import fr.descentecanyon.app.ui.test.TestTags
import org.maplibre.android.geometry.LatLngBounds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CanyonPointsMapScreen(
    canyonId: Int,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** From a link: the point nearest to these coordinates ("lat,lon"), or the shared track, shown first. */
    focus: String? = null,
    trackId: String? = null,
    onOpenEmergency: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: CanyonDetailViewModel = hiltViewModel(),
    tracksViewModel: CommunityTracksViewModel = hiltViewModel(),
    offlineViewModel: CanyonOfflineMapViewModel = hiltViewModel(),
) {
    val uiState = viewModel.uiState.collectAsStateWithLifecycle().value
    val tracksState = tracksViewModel.uiState.collectAsStateWithLifecycle().value
    val offlineAvailable = offlineViewModel.available.collectAsStateWithLifecycle().value
    val offlineAreas = offlineViewModel.areas.collectAsStateWithLifecycle().value

    LaunchedEffect(canyonId) {
        viewModel.ensureWatershedGeometryLoaded()
    }

    Scaffold(
        modifier = modifier.testTag(TestTags.CANYON_POINTS_MAP),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { innerPadding ->
        when {
            uiState.isLoading && uiState.canyonDetail == null -> Box(
                modifier = Modifier.fillMaxSize().padding(contentPadding).padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            uiState.canyonDetail != null -> CanyonPointsMapContent(
                detail = uiState.canyonDetail,
                watershedGeometryJson = uiState.watershedGeometryJson,
                tracks = tracksState.tracks,
                onBackClick = onBackClick,
                onOpenEmergency = onOpenEmergency,
                modifier = Modifier.padding(contentPadding),
                linkFocus = focus?.split(',')?.takeIf { it.size == 2 }?.let { (lat, lon) ->
                    lat.toDoubleOrNull()?.let { latitude -> lon.toDoubleOrNull()?.let { longitude -> latitude to longitude } }
                },
                linkTrackId = trackId,
                offlineMap = OfflineMapUi(
                    area = offlineAreas.firstOrNull { it.canyonId == uiState.canyonDetail.canyon.id },
                    onDownload = { offlineViewModel.download(uiState.canyonDetail.canyon.id) },
                    onDelete = { offlineViewModel.delete(uiState.canyonDetail.canyon.id) },
                ).takeIf { offlineAvailable && uiState.canyonDetail.geoPoints.isNotEmpty() },
            )

            else -> Box(
                modifier = Modifier.fillMaxSize().padding(contentPadding).padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) { Text(uiState.error?.asString() ?: stringResource(R.string.error_generic)) }
        }
    }
}

/** A point of a link this close to one of the canyon's is that point (the link rounds its coordinates). */
private const val LINK_POINT_KM = 0.25

/** Zoom at which a point picked in the strip is shown, unless the map is already closer. */
private const val POINT_FOCUS_ZOOM = 14.5

/** Zoom of the camera that follows the user: the path and the bends of the canyon can be read. */
private const val LOCATION_FOCUS_ZOOM = 15.0

/** Room left by the controls when the map frames the canyon (top bar, side buttons, points strip and scale), plus a marker radius. */
private val FIT_PADDING = MapFitPadding(start = 40f, top = 96f, end = 88f, bottom = 140f)

@Composable
private fun CanyonPointsMapContent(
    detail: CanyonDetail,
    watershedGeometryJson: String?,
    tracks: CommunityTracks?,
    onBackClick: () -> Unit,
    onOpenEmergency: () -> Unit,
    modifier: Modifier = Modifier,
    linkFocus: Pair<Double, Double>? = null,
    linkTrackId: String? = null,
    offlineMap: OfflineMapUi? = null,
) {
    val context = LocalContext.current
    val appLinks = LocalAppLinks.current
    val snackbarHostState = remember { SnackbarHostState() }
    val canyonId = detail.canyon.id
    val hasWatershedPolygon = !watershedGeometryJson.isNullOrBlank()
    var showWatershed by rememberSaveable(canyonId) { mutableStateOf(false) }
    // What is drawn besides the points, in one panel: the shared tracks (all by default, each can be
    // hidden, set-aside ones on demand) and the watershed.
    var layersOpen by rememberSaveable(canyonId) { mutableStateOf(false) }
    var hiddenTrackIds by rememberSaveable(canyonId) { mutableStateOf(listOf<String>()) }
    var showDiscreditedTracks by rememberSaveable(canyonId) { mutableStateOf(false) }
    val orderedTracks = tracks?.ordered.orEmpty()
    val trackLines = remember(orderedTracks, hiddenTrackIds, showDiscreditedTracks) {
        orderedTracks.mapIndexedNotNull { index, track ->
            val shown = track.id !in hiddenTrackIds && (track.standing != TrackStanding.DISCREDITED || showDiscreditedTracks)
            track.toMapTrackLine(index).takeIf { shown }
        }
    }
    val hasLayers = hasWatershedPolygon || orderedTracks.isNotEmpty() || offlineMap != null
    // The points in the order of a day out (parkings, start, exit, the others); the map knows them by rank + 1.
    val points = remember(detail.geoPoints) { detail.geoPoints.sortedBy { it.type.navigationPriority() } }
    val mapPoints = remember(points, context) {
        points.mapIndexed { index, point ->
            MapPoint(index + 1, point.latitude, point.longitude, point.type, point.navigationLabel(context))
        }
    }
    var selectedPointId by rememberSaveable(canyonId) { mutableStateOf<Int?>(null) }
    var camera by remember { mutableStateOf<MapCameraState?>(null) }
    var focusRequest by remember { mutableStateOf<MapFocusRequest?>(null) }
    var boundsRequest by remember { mutableStateOf<MapBoundsRequest?>(null) }
    var fitRequestId by remember { mutableIntStateOf(0) }
    var locationMessage by remember { mutableStateOf<String?>(null) }
    val location = rememberMapLocation(canyonId) { locationMessage = it }
    val distances = remember(points, location.userLocation) {
        points.map { point ->
            location.userLocation?.let { haversineKm(it.latitude, it.longitude, point.latitude, point.longitude) * 1_000 }
        }
    }

    /** Picks a point from the strip: the map goes to it (and stops following the user) and its card opens. */
    fun showPoint(id: Int) {
        val point = points.getOrNull(id - 1) ?: return
        selectedPointId = id
        layersOpen = false
        location.stopFollowing()
        focusRequest = MapFocusRequest(
            id = (focusRequest?.id ?: 0) + 1,
            latitude = point.latitude,
            longitude = point.longitude,
            zoom = maxOf(camera?.zoom ?: 0.0, POINT_FOCUS_ZOOM),
        )
    }

    LinkTargetEffect(
        canyonId = canyonId,
        linkFocus = linkFocus,
        linkTrackId = linkTrackId,
        points = points,
        tracks = orderedTracks,
        onShowPoint = ::showPoint,
        onFocusOn = { latitude, longitude ->
            focusRequest =
                MapFocusRequest(id = (focusRequest?.id ?: 0) + 1, latitude = latitude, longitude = longitude, zoom = POINT_FOCUS_ZOOM)
        },
        onShowTrack = { track ->
            hiddenTrackIds = hiddenTrackIds - track.id
            if (track.standing == TrackStanding.DISCREDITED) showDiscreditedTracks = true
            boundsRequest = MapBoundsRequest(
                id = (boundsRequest?.id ?: 0) + 1,
                south = track.bounds.minLatitude,
                west = track.bounds.minLongitude,
                north = track.bounds.maxLatitude,
                east = track.bounds.maxLongitude,
            )
        },
    )

    LaunchedEffect(locationMessage) {
        locationMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            locationMessage = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        MapLibreView(
            markers = emptyList(),
            userLatitude = location.userLocation?.latitude,
            userLongitude = location.userLocation?.longitude,
            userBearingDegrees = location.heading.degrees,
            userTrackingMode = location.trackingMode,
            // Under the emergency button, clear of the side buttons and of the panels at the bottom.
            compassTopMargin = 72.dp,
            attributionTopMargin = 68.dp,
            resetNorthRequestId = location.resetNorthRequestId,
            onMarkerClick = {},
            onMapInteraction = {
                selectedPointId = null
                layersOpen = false
            },
            onCameraChanged = { camera = it },
            clusterMarkers = false,
            watershedGeometryJson = watershedGeometryJson,
            watershedBounds = detail.watershed?.bounds?.toLatLngBounds(),
            showWatershed = showWatershed,
            trackLines = trackLines,
            points = mapPoints,
            selectedPointId = selectedPointId,
            onPointClick = { id ->
                selectedPointId = id
                layersOpen = false
            },
            fitPadding = FIT_PADDING,
            fitRequestId = fitRequestId,
            focusRequest = focusRequest,
            boundsRequest = boundsRequest,
            locationFocusZoom = LOCATION_FOCUS_ZOOM,
            onUserCameraMove = location.stopFollowing,
            onCameraBearingChanged = location.onCameraBearingChanged,
            modifier = Modifier.fillMaxSize(),
        )

        MapTopBar(
            title = detail.canyon.nom,
            onBackClick = onBackClick,
            onOpenEmergency = onOpenEmergency,
            modifier = Modifier.align(Alignment.TopStart),
        )

        MapSideButtons(
            hasLayers = hasLayers,
            layersOpen = layersOpen,
            onToggleLayers = {
                layersOpen = !layersOpen
                if (layersOpen) selectedPointId = null
            },
            onRecenter = {
                location.stopFollowing()
                fitRequestId += 1
            },
            location = location,
            modifier = Modifier.align(Alignment.CenterEnd),
        )

        if (layersOpen && hasLayers) {
            MapLayersPanel(
                hasWatershed = hasWatershedPolygon,
                showWatershed = showWatershed,
                watershedAreaKm2 = detail.watershed?.areaKm2,
                onShowWatershedChange = { showWatershed = it },
                tracks = orderedTracks,
                hiddenTrackIds = hiddenTrackIds,
                showDiscredited = showDiscreditedTracks,
                onToggleTrack = { id -> hiddenTrackIds = if (id in hiddenTrackIds) hiddenTrackIds - id else hiddenTrackIds + id },
                onShowDiscreditedChange = { showDiscreditedTracks = it },
                offlineMap = offlineMap,
                onClose = { layersOpen = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 72.dp, end = 72.dp, start = 12.dp),
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 72.dp, start = 16.dp, end = 16.dp),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            camera?.let { MapScaleBar(latitude = it.latitude, zoom = it.zoom) }
            points.getOrNull((selectedPointId ?: 0) - 1)?.let { point ->
                val pointName = point.displayName()
                PointCard(
                    point = point,
                    distanceMeters = distances.getOrNull(points.indexOf(point)),
                    onNavigate = { context.navigateTo(point) { locationMessage = it } },
                    onCopyCoordinates = { context.copyCoordinates(point) { locationMessage = it } },
                    onClose = { selectedPointId = null },
                    onShare = appLinks.canyonPoint(canyonId, detail.canyon.nom, point.latitude, point.longitude)?.let { link ->
                        { context.shareText("$pointName — ${detail.canyon.nom}\n$link") }
                    },
                )
            }
            if (points.isNotEmpty()) {
                PointsStrip(
                    points = points,
                    selectedId = selectedPointId,
                    distances = distances,
                    onPointClick = { id -> if (id == selectedPointId) selectedPointId = null else showPoint(id) },
                )
            }
        }
    }
}

/**
 * A link names a point or a shared track: shown once, when the points and the tracks are there. The
 * point nearest to the link's coordinates is picked ([onShowPoint], by rank), or the coordinates are
 * just looked at ([onFocusOn]); a track is shown with all its extent ([onShowTrack]).
 */
@Composable
private fun LinkTargetEffect(
    canyonId: Int,
    linkFocus: Pair<Double, Double>?,
    linkTrackId: String?,
    points: List<GeoPoint>,
    tracks: List<CommunityTrack>,
    onShowPoint: (Int) -> Unit,
    onFocusOn: (latitude: Double, longitude: Double) -> Unit,
    onShowTrack: (CommunityTrack) -> Unit,
) {
    var linkShown by rememberSaveable(canyonId) { mutableStateOf(false) }
    LaunchedEffect(points, tracks, linkShown) {
        if (linkShown) return@LaunchedEffect
        if (linkFocus != null) {
            val (latitude, longitude) = linkFocus
            val nearest = points.withIndex().minByOrNull { (_, point) -> haversineKm(latitude, longitude, point.latitude, point.longitude) }
            if (nearest != null && haversineKm(latitude, longitude, nearest.value.latitude, nearest.value.longitude) <= LINK_POINT_KM) {
                onShowPoint(nearest.index + 1)
            } else {
                onFocusOn(latitude, longitude)
            }
            linkShown = true
        } else if (linkTrackId != null) {
            val track = tracks.firstOrNull { it.id == linkTrackId } ?: return@LaunchedEffect
            onShowTrack(track)
            linkShown = true
        } else {
            linkShown = true
        }
    }
}

private fun Context.navigateTo(point: GeoPoint, onUnavailable: (String) -> Unit) {
    val label = Uri.encode(point.navigationLabel(this))
    val uri = "geo:${point.latitude},${point.longitude}?q=${point.latitude},${point.longitude}($label)".toUri()
    try {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_VIEW, uri),
                resources.getString(R.string.navigate_chooser_title),
            ),
        )
    } catch (_: ActivityNotFoundException) {
        onUnavailable(resources.getString(R.string.map_navigation_unavailable))
    }
}

private fun Context.copyCoordinates(point: GeoPoint, onCopied: (String) -> Unit) {
    val coordinates = point.coordinatesText()
    getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText(point.navigationLabel(this), coordinates))
    // Android 13+ confirms clipboard writes itself.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        onCopied(resources.getString(R.string.coordinates_copied, coordinates))
    }
}

private fun GeoBounds.toLatLngBounds(): LatLngBounds = LatLngBounds.Builder()
    .include(org.maplibre.android.geometry.LatLng(minLatitude, minLongitude))
    .include(org.maplibre.android.geometry.LatLng(maxLatitude, maxLongitude))
    .build()

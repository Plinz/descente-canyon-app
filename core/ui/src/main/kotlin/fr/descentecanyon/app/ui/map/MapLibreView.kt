@file:Suppress("DEPRECATION")

package fr.descentecanyon.app.ui.map

import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.map.LocalMapStyleUri
import fr.descentecanyon.app.map.MAP_STYLE_URI
import kotlin.math.cos
import kotlin.math.roundToInt
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.Marker
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.maps.widgets.CompassView
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

internal const val TAG = "MapLibreView"

/** An area smaller than this (in degrees) is shown around its centre at [SINGLE_PLACE_ZOOM]. */
private const val MIN_BOUNDS_SPAN_DEGREES = 0.02
private const val SINGLE_PLACE_ZOOM = 11.5
private const val BOUNDS_ANIMATION_MS = 600

/** Closest zoom when framing with a [MapFitPadding]: a few points close together, or a single one. */
private const val FIT_MAX_ZOOM = 15.5
private const val FIT_SINGLE_POINT_ZOOM = 14.5

/** How far from a point's centre a tap still picks it. */
private const val POINT_TAP_RADIUS_DP = 22f

enum class UserTrackingMode {
    NONE,
    LOCATION,
    HEADING,
}

@Composable
fun MapLibreView(
    markers: List<CanyonSummary>,
    userLatitude: Double?,
    userLongitude: Double?,
    userBearingDegrees: Double? = null,
    userTrackingMode: UserTrackingMode = UserTrackingMode.NONE,
    positionCompassWithControls: Boolean = false,
    compassTopMargin: Dp? = null,
    compassEndMargin: Dp = 12.dp,
    compassFadeFacingNorth: Boolean = true,
    // Places the map data attribution ("i" button) at the top start, below the given margin, when
    // the bottom of the map is covered by app content (sheets, panels).
    attributionTopMargin: Dp? = null,
    onMarkerClick: (Int) -> Unit,
    onMapInteraction: () -> Unit = {},
    onVisibleBoundsChanged: (LatLngBounds) -> Unit = {},
    onCameraChanged: (MapCameraState) -> Unit = {},
    onUserCameraMove: () -> Unit = {},
    onCameraBearingChanged: (Double) -> Unit = {},
    clusterMarkers: Boolean = true,
    watershedGeometryJson: String? = null,
    watershedBounds: LatLngBounds? = null,
    showWatershed: Boolean = false,
    /** Shared GPS tracks drawn under the points. */
    trackLines: List<MapTrackLine> = emptyList(),
    /** Points of a canyon, drawn with their pictogram and name above the tracks; a tap on one gives its id. */
    points: List<MapPoint> = emptyList(),
    selectedPointId: Int? = null,
    onPointClick: (Int) -> Unit = {},
    /** Frames the points, tracks and watershed tightly, clear of the controls; a new [fitRequestId] frames them again. */
    fitPadding: MapFitPadding? = null,
    fitRequestId: Int = 0,
    /** Closest zoom of the camera that follows the user. */
    locationFocusZoom: Double = USER_LOCATION_FOCUS_ZOOM,
    persistedCameraState: MapCameraState? = null,
    focusLocationRequestId: Int = 0,
    focusRequest: MapFocusRequest? = null,
    /** Shows an area (the canyons found), once per new request. */
    boundsRequest: MapBoundsRequest? = null,
    resetNorthRequestId: Int = 0,
    styleUri: String = LocalMapStyleUri.current,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val renderState = remember { MapRenderState(context) }
    // Insets settle after composition during a rotation. Keep the renderer instance stable
    // while its compass margins are refreshed by updateData.
    val mapOptions = remember(context) {
        createMapOptions(
            context = context,
            positionCompassWithControls = positionCompassWithControls,
            compassTopMargin = compassTopMargin,
            compassEndMargin = compassEndMargin,
            compassFadeFacingNorth = compassFadeFacingNorth,
            attributionTopMargin = attributionTopMargin,
        )
    }
    val mapView = remember(mapOptions) {
        MapLibre.getInstance(context)
        MapView(context, mapOptions).apply { onCreate(Bundle()) }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> Unit
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    DisposableEffect(mapView) {
        val refreshCompass = Runnable { renderState.refreshCompass() }
        val listener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            mapView.excludeMapControlsFromBackGesture()
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                // MapLibre posts its own UI reset after this layout pass.
                mapView.removeCallbacks(refreshCompass)
                mapView.postDelayed(refreshCompass, 100L)
            }
        }
        mapView.addOnLayoutChangeListener(listener)
        onDispose {
            mapView.removeOnLayoutChangeListener(listener)
            mapView.removeCallbacks(refreshCompass)
        }
    }

    AndroidView(
        factory = {
            mapView.apply {
                getMapAsync { map ->
                    renderState.bindMap(
                        map = map,
                        onMarkerClick = onMarkerClick,
                        onMapInteraction = onMapInteraction,
                        styleUri = styleUri,
                        positionCompassWithControls = positionCompassWithControls,
                        compassTopMargin = compassTopMargin,
                        compassEndMargin = compassEndMargin,
                        compassFadeFacingNorth = compassFadeFacingNorth,
                        attributionTopMargin = attributionTopMargin,
                    )
                }
            }
        },
        modifier = modifier,
        update = {
            renderState.updateData(
                markers = markers,
                userLatitude = userLatitude,
                userLongitude = userLongitude,
                userBearingDegrees = userBearingDegrees,
                userTrackingMode = userTrackingMode,
                positionCompassWithControls = positionCompassWithControls,
                compassTopMargin = compassTopMargin,
                compassEndMargin = compassEndMargin,
                compassFadeFacingNorth = compassFadeFacingNorth,
                attributionTopMargin = attributionTopMargin,
                onMarkerClick = onMarkerClick,
                onMapInteraction = onMapInteraction,
                onVisibleBoundsChanged = onVisibleBoundsChanged,
                onCameraChanged = onCameraChanged,
                onUserCameraMove = onUserCameraMove,
                onCameraBearingChanged = onCameraBearingChanged,
                clusterMarkers = clusterMarkers,
                watershedGeometryJson = watershedGeometryJson,
                watershedBounds = watershedBounds,
                showWatershed = showWatershed,
                trackLines = trackLines,
                points = points,
                selectedPointId = selectedPointId,
                onPointClick = onPointClick,
                fitPadding = fitPadding,
                fitRequestId = fitRequestId,
                locationFocusZoom = locationFocusZoom,
                persistedCameraState = persistedCameraState,
                focusLocationRequestId = focusLocationRequestId,
                focusRequest = focusRequest,
                boundsRequest = boundsRequest,
                resetNorthRequestId = resetNorthRequestId,
                styleUri = styleUri,
            )
        },
    )
}

private fun createMapOptions(
    context: android.content.Context,
    positionCompassWithControls: Boolean,
    compassTopMargin: Dp?,
    compassEndMargin: Dp,
    compassFadeFacingNorth: Boolean,
    attributionTopMargin: Dp?,
): MapLibreMapOptions {
    val density = context.resources.displayMetrics.density
    return MapLibreMapOptions()
        .compassEnabled(true)
        .compassFadesWhenFacingNorth(compassFadeFacingNorth)
        .logoEnabled(false)
        .apply {
            if (attributionTopMargin != null) {
                attributionGravity(Gravity.START or Gravity.TOP)
                attributionMargins(attributionMargins(attributionTopMargin, density))
            }
        }
        .apply {
            when {
                compassTopMargin != null -> {
                    compassGravity(Gravity.END or Gravity.TOP)
                    compassMargins(
                        intArrayOf(
                            0,
                            (compassTopMargin.value * density).roundToInt(),
                            (compassEndMargin.value * density).roundToInt(),
                            0,
                        ),
                    )
                }

                positionCompassWithControls -> {
                    compassGravity(Gravity.END or Gravity.CENTER_VERTICAL)
                    compassMargins(
                        intArrayOf(
                            0,
                            0,
                            (compassEndMargin.value * density).roundToInt(),
                            (58 * density).roundToInt(),
                        ),
                    )
                }
            }
        }
}

private class MapRenderState(private val context: android.content.Context) {
    private enum class RenderMode {
        VECTOR,
        ANNOTATION,
    }

    private var map: MapLibreMap? = null
    private var markers: List<CanyonSummary> = emptyList()
    private var userLatitude: Double? = null
    private var userLongitude: Double? = null
    private var userBearingDegrees: Double? = null
    private var userTrackingMode: UserTrackingMode = UserTrackingMode.NONE
    private var positionCompassWithControls: Boolean = false
    private var compassTopMargin: Dp? = null
    private var compassEndMargin: Dp = 12.dp
    private var compassFadeFacingNorth: Boolean = true
    private var attributionTopMargin: Dp? = null
    private var onMarkerClick: (Int) -> Unit = {}
    private var onMapInteraction: () -> Unit = {}
    private var onVisibleBoundsChanged: (LatLngBounds) -> Unit = {}
    private var onCameraChanged: (MapCameraState) -> Unit = {}
    private var onUserCameraMove: () -> Unit = {}
    private var onCameraBearingChanged: (Double) -> Unit = {}
    private var clusterMarkers: Boolean = true
    private var watershedGeometryJson: String? = null
    private var trackLines: List<MapTrackLine> = emptyList()
    private var points: List<MapPoint> = emptyList()
    private var selectedPointId: Int? = null
    private var onPointClick: (Int) -> Unit = {}
    private var fitPadding: MapFitPadding? = null
    private var fitRequestId: Int = 0
    private var lastFitRequestId: Int = 0
    private var locationFocusZoom: Double = USER_LOCATION_FOCUS_ZOOM
    private var lastPointLabels: List<Pair<Int, String>>? = null
    private var watershedBounds: LatLngBounds? = null
    private var showWatershed: Boolean = false
    private var persistedCameraState: MapCameraState? = null
    private var focusLocationRequestId: Int = 0
    private var lastFocusedLocationRequestId: Int = 0
    private var focusRequest: MapFocusRequest? = null
    private var lastFocusRequestId: Int = 0
    private var boundsRequest: MapBoundsRequest? = null
    private var lastBoundsRequestId: Int = 0
    private var resetNorthRequestId: Int = 0
    private var lastResetNorthRequestId: Int = 0
    private var lastFollowSignature: Int? = null
    private var listenersAttached = false
    private var lastRenderSignature: Int? = null
    private var lastFitDataSignature: Int? = null
    private var didFitCamera = false
    private var styleUri: String = MAP_STYLE_URI
    private var renderMode: RenderMode? = null

    fun bindMap(
        map: MapLibreMap,
        onMarkerClick: (Int) -> Unit,
        onMapInteraction: () -> Unit,
        styleUri: String,
        positionCompassWithControls: Boolean,
        compassTopMargin: Dp?,
        compassEndMargin: Dp,
        compassFadeFacingNorth: Boolean,
        attributionTopMargin: Dp?,
    ) {
        this.map = map
        this.onMarkerClick = onMarkerClick
        this.onMapInteraction = onMapInteraction
        this.styleUri = styleUri
        this.positionCompassWithControls = positionCompassWithControls
        this.compassTopMargin = compassTopMargin
        this.compassEndMargin = compassEndMargin
        this.compassFadeFacingNorth = compassFadeFacingNorth
        this.attributionTopMargin = attributionTopMargin
        configureCompass(map)
        map.setStyle(Style.Builder().fromUri(styleUri)) {
            renderMode = null
            configureCompass(map)
            if (!listenersAttached) {
                attachListeners(map)
                listenersAttached = true
            }
            runCatching {
                render(force = true)
            }.onFailure { throwable ->
                Log.e(TAG, "Unable to render map after style load", throwable)
            }
            // Requests made while the style was loading.
            maybeFocusOnRequest()
        }
    }

    fun updateData(
        markers: List<CanyonSummary>,
        userLatitude: Double?,
        userLongitude: Double?,
        userBearingDegrees: Double?,
        userTrackingMode: UserTrackingMode,
        positionCompassWithControls: Boolean,
        compassTopMargin: Dp?,
        compassEndMargin: Dp,
        compassFadeFacingNorth: Boolean,
        attributionTopMargin: Dp?,
        onMarkerClick: (Int) -> Unit,
        onMapInteraction: () -> Unit,
        onVisibleBoundsChanged: (LatLngBounds) -> Unit,
        onCameraChanged: (MapCameraState) -> Unit,
        onUserCameraMove: () -> Unit,
        onCameraBearingChanged: (Double) -> Unit,
        clusterMarkers: Boolean,
        watershedGeometryJson: String?,
        watershedBounds: LatLngBounds?,
        showWatershed: Boolean,
        trackLines: List<MapTrackLine>,
        points: List<MapPoint>,
        selectedPointId: Int?,
        onPointClick: (Int) -> Unit,
        fitPadding: MapFitPadding?,
        fitRequestId: Int,
        locationFocusZoom: Double,
        persistedCameraState: MapCameraState?,
        focusLocationRequestId: Int,
        focusRequest: MapFocusRequest?,
        boundsRequest: MapBoundsRequest?,
        resetNorthRequestId: Int,
        styleUri: String,
    ) {
        this.markers = markers
        this.userLatitude = userLatitude
        this.userLongitude = userLongitude
        this.userBearingDegrees = userBearingDegrees
        this.userTrackingMode = userTrackingMode
        this.positionCompassWithControls = positionCompassWithControls
        this.compassTopMargin = compassTopMargin
        this.compassEndMargin = compassEndMargin
        this.compassFadeFacingNorth = compassFadeFacingNorth
        this.attributionTopMargin = attributionTopMargin
        this.onMarkerClick = onMarkerClick
        this.onMapInteraction = onMapInteraction
        this.onVisibleBoundsChanged = onVisibleBoundsChanged
        this.onCameraChanged = onCameraChanged
        this.onUserCameraMove = onUserCameraMove
        this.onCameraBearingChanged = onCameraBearingChanged
        this.clusterMarkers = clusterMarkers
        this.watershedGeometryJson = watershedGeometryJson
        this.watershedBounds = watershedBounds
        this.showWatershed = showWatershed
        this.trackLines = trackLines
        this.points = points
        this.selectedPointId = selectedPointId
        this.onPointClick = onPointClick
        this.fitPadding = fitPadding
        this.fitRequestId = fitRequestId
        this.locationFocusZoom = locationFocusZoom
        this.persistedCameraState = persistedCameraState
        this.focusLocationRequestId = focusLocationRequestId
        this.focusRequest = focusRequest
        this.boundsRequest = boundsRequest
        this.resetNorthRequestId = resetNorthRequestId
        map?.let(::configureCompass)

        if (this.styleUri != styleUri) {
            this.styleUri = styleUri
            lastRenderSignature = null
            didFitCamera = false
            map?.setStyle(Style.Builder().fromUri(styleUri)) {
                renderMode = null
                this@MapRenderState.map?.let(::configureCompass)
                render(force = true)
            }
            return
        }

        // Showing or hiding a track never moves the camera: only the points and the watershed refit it.
        val fitDataSignature = buildFitDataSignature(markers, watershedBounds, watershedGeometryJson, showWatershed) * 31 +
            pointSignature(points, selectedId = null)
        if (fitDataSignature != lastFitDataSignature) {
            lastFitDataSignature = fitDataSignature
            didFitCamera = false
        }

        runCatching {
            render(force = false)
        }.onFailure { throwable ->
            Log.e(TAG, "Unable to refresh map data", throwable)
        }

        maybeResetNorth()
        maybeRefit()
        maybeFocusOnLocation()
        maybeFocusOnRequest()
        maybeShowBoundsRequest()
    }

    private fun maybeShowBoundsRequest() {
        val map = map ?: return
        val request = boundsRequest ?: return
        if (request.id == lastBoundsRequestId) return

        lastBoundsRequestId = request.id
        didFitCamera = true
        val (top, bottom) = fitMargins(map.height.roundToInt(), request.paddingTop, request.paddingBottom)
        val (left, right) = fitMargins(map.width.roundToInt(), request.paddingSides, request.paddingSides)
        // One canyon (or a few at the same place) is shown at a readable zoom, not at the deepest one.
        val isOnePlace = request.north - request.south < MIN_BOUNDS_SPAN_DEGREES && request.east - request.west < MIN_BOUNDS_SPAN_DEGREES
        runCatching {
            val zoom = if (isOnePlace) {
                SINGLE_PLACE_ZOOM
            } else {
                map.getCameraForLatLngBounds(
                    LatLngBounds.from(request.north, request.east, request.south, request.west),
                    intArrayOf(left, top, right, bottom),
                    0.0,
                    0.0,
                )?.zoom ?: return
            }
            // In the middle of the room between the controls, not of the screen, north up.
            val density = context.resources.displayMetrics.density.toDouble()
            val target = clearAreaCenter(
                south = request.south,
                west = request.west,
                north = request.north,
                east = request.east,
                zoom = zoom,
                topDp = top / density,
                bottomDp = bottom / density,
                leftDp = left / density,
                rightDp = right / density,
            )
            val update = CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(target).zoom(zoom).bearing(0.0).tilt(0.0).build(),
            )
            map.animateCamera(update, BOUNDS_ANIMATION_MS)
        }.onFailure { throwable ->
            Log.e(TAG, "Unable to show the requested area", throwable)
        }
    }

    private fun maybeFocusOnRequest() {
        val map = map ?: return
        val request = focusRequest ?: return
        if (request.id == lastFocusRequestId) return

        lastFocusRequestId = request.id
        didFitCamera = true
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(request.latitude, request.longitude), request.zoom), 500)
    }

    private fun attachListeners(map: MapLibreMap) {
        map.addOnCameraIdleListener {
            configureCompass(map)
            if (clusterMarkers) {
                runCatching {
                    refreshViewportDerivedSources(map)
                }.onFailure { throwable ->
                    Log.e(TAG, "Unable to refresh clustered map after camera idle", throwable)
                }
            }
            dispatchVisibleBounds(map)
            onCameraBearingChanged(normalizeBearing(map.cameraPosition.bearing))
        }
        map.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                onUserCameraMove()
            }
        }
        map.setOnMarkerClickListener { marker ->
            if (!clusterMarkers) {
                handleAnnotationTap(marker)
            }
            !clusterMarkers
        }
        map.addOnMapClickListener { latLng ->
            if (!clusterMarkers) {
                pointAt(map, latLng)?.let { pointId ->
                    onPointClick(pointId)
                    return@addOnMapClickListener true
                }
                onMapInteraction()
                return@addOnMapClickListener false
            }
            handleClusteredTap(map, latLng)
        }
    }

    private fun configureCompass(map: MapLibreMap) {
        val density = context.resources.displayMetrics.density
        map.uiSettings.isLogoEnabled = false
        attributionTopMargin?.let { topMargin ->
            map.uiSettings.setAttributionGravity(Gravity.START or Gravity.TOP)
            val margins = attributionMargins(topMargin, density)
            map.uiSettings.setAttributionMargins(margins[0], margins[1], margins[2], margins[3])
        }
        map.uiSettings.setCompassEnabled(true)
        map.uiSettings.setCompassFadeFacingNorth(compassFadeFacingNorth)
        when {
            compassTopMargin != null -> {
                map.uiSettings.setCompassGravity(Gravity.END or Gravity.TOP)
                map.uiSettings.setCompassMargins(
                    0,
                    (compassTopMargin!!.value * density).roundToInt(),
                    (compassEndMargin.value * density).roundToInt(),
                    0,
                )
            }

            positionCompassWithControls -> {
                map.uiSettings.setCompassGravity(Gravity.END or Gravity.CENTER_VERTICAL)
                map.uiSettings.setCompassMargins(
                    0,
                    0,
                    (compassEndMargin.value * density).roundToInt(),
                    (58 * density).roundToInt(),
                )
            }
        }
    }

    fun refreshCompass() {
        map?.let(::configureCompass)
    }

    private fun handleAnnotationTap(marker: Marker) {
        val canyonId = marker.snippet.orEmpty()
            .removePrefix("canyon:")
            .toIntOrNull()
            ?: return
        onMarkerClick(canyonId)
    }

    private fun handleClusteredTap(map: MapLibreMap, latLng: LatLng): Boolean {
        val screenPoint = map.projection.toScreenLocation(latLng)
        val detailClusterFeature = map.queryRenderedFeatures(
            screenPoint,
            CANYON_VISIBLE_CLUSTER_LAYER_ID,
            CANYON_VISIBLE_CLUSTER_COUNT_LAYER_ID,
        ).firstOrNull()
        if (detailClusterFeature != null) {
            onMapInteraction()
            zoomToCluster(map, detailClusterFeature, CANYON_VISIBLE_SOURCE_ID)
            return true
        }

        val clusterFeature = map.queryRenderedFeatures(
            screenPoint,
            CANYON_CLUSTER_LAYER_ID,
            CANYON_CLUSTER_COUNT_LAYER_ID,
        ).firstOrNull()
        if (clusterFeature != null) {
            onMapInteraction()
            zoomToCluster(map, clusterFeature, CANYON_SOURCE_ID)
            return true
        }

        val canyonFeature = map.queryRenderedFeatures(
            screenPoint,
            *CANYON_TAP_LAYER_IDS.toTypedArray(),
        ).firstOrNull()
        val canyonId = canyonFeature?.getNumberProperty(PROPERTY_CANYON_ID)?.toInt()
            ?: canyonFeature?.getStringProperty(PROPERTY_CANYON_ID)?.toIntOrNull()
            ?: run {
                onMapInteraction()
                return false
            }
        onMarkerClick(canyonId)
        return true
    }

    private fun zoomToCluster(map: MapLibreMap, clusterFeature: Feature, sourceId: String) {
        val geometry = clusterFeature.geometry() as? Point ?: return
        val source = map.style?.getSourceAs<GeoJsonSource>(sourceId)
        val expansionZoom = runCatching {
            source?.getClusterExpansionZoom(clusterFeature)
                ?.toDouble()
        }.getOrNull()
        map.animateCamera(
            CameraUpdateFactory.newLatLngZoom(
                LatLng(geometry.latitude(), geometry.longitude()),
                clusterTapTargetZoom(map.cameraPosition.zoom, expansionZoom),
            ),
            350,
        )
    }

    private fun render(force: Boolean) {
        val map = map ?: return
        val style = map.style ?: return
        val signature = buildRenderSignature(
            markers = markers,
            userLatitude = userLatitude,
            userLongitude = userLongitude,
            userBearingDegrees = userBearingDegrees,
            userTrackingMode = userTrackingMode,
            clusterMarkers = clusterMarkers,
            watershedGeometryJson = watershedGeometryJson,
            showWatershed = showWatershed,
        ) * 31 + trackSignature(trackLines) * 17 + pointSignature(points, selectedPointId)
        if (!force && lastRenderSignature == signature) return
        lastRenderSignature = signature

        updateWatershed(style)
        updateTracks(style)
        updatePoints(style, force)

        if (clusterMarkers) {
            renderVector(style, map)
        } else {
            renderAnnotated(style, map)
        }

        if (!didFitCamera) {
            val restored = restoreCamera(map)
            if (!restored) {
                fitCamera(
                    map = map,
                    coordinates = canyonCoordinates() + pointCoordinates() + trackCoordinates(),
                    watershedBounds = watershedBounds.takeIf { showWatershed && !watershedGeometryJson.isNullOrBlank() },
                )
            }
            didFitCamera = true
        }

        dispatchVisibleBounds(map)
    }

    private fun renderVector(style: Style, map: MapLibreMap) {
        if (renderMode != RenderMode.VECTOR) {
            map.clear()
            renderMode = RenderMode.VECTOR
        }
        ensureVectorStyle(style)
        updateVisiblePointSource(style, map)
        style.getSourceAs<GeoJsonSource>(USER_SOURCE_ID)?.setGeoJson(buildUserFeatureCollection(userLatitude, userLongitude))
    }

    private fun refreshViewportDerivedSources(map: MapLibreMap) {
        val style = map.style ?: return
        if (renderMode != RenderMode.VECTOR) return
        updateVisiblePointSource(style, map)
    }

    private fun updateVisiblePointSource(style: Style, map: MapLibreMap) {
        val visibleMarkers = filterMarkersInViewport(markers, map)
        val detailMode = shouldShowDetailPoints(map.cameraPosition.zoom, visibleMarkers.size)
        style.getSourceAs<GeoJsonSource>(CANYON_SOURCE_ID)?.setGeoJson(
            if (detailMode) EMPTY_FEATURE_COLLECTION else buildCanyonFeatureCollection(markers),
        )
        style.getSourceAs<GeoJsonSource>(CANYON_VISIBLE_SOURCE_ID)?.setGeoJson(
            if (detailMode) {
                buildCanyonFeatureCollection(visibleMarkers)
            } else {
                EMPTY_FEATURE_COLLECTION
            },
        )
    }

    private fun renderAnnotated(style: Style, map: MapLibreMap) {
        clearClusteredSources(style)
        val iconFactory = IconFactory.getInstance(context)
        map.clear()
        renderMode = RenderMode.ANNOTATION
        buildAnnotationMarkers().forEach { marker ->
            map.addMarker(marker.toMarkerOptions(iconFactory, context))
        }
    }

    private fun fitCamera(map: MapLibreMap, coordinates: List<LatLng>, watershedBounds: LatLngBounds?, animate: Boolean = false) {
        if (coordinates.isEmpty() && watershedBounds == null) return
        fitPadding?.let { padding ->
            fitCameraClear(map, coordinates, watershedBounds, padding, animate)
            return
        }

        if (coordinates.size == 1 && watershedBounds == null) {
            map.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    coordinates.first(),
                    13.6,
                ),
            )
            return
        }

        val bounds = LatLngBounds.Builder().apply {
            coordinates.forEach(::include)
            watershedBounds?.let {
                include(it.northEast)
                include(it.southWest)
            }
        }.build()

        val camera = map.getCameraForLatLngBounds(bounds, intArrayOf(96, 96, 96, 164))
        if (camera != null) {
            val adjustedZoom = coordinates.takeIf { it.isNotEmpty() }?.let(::preferredZoom)?.let { minOf(camera.zoom, it) }
                ?: camera.zoom
            val target = camera.target ?: coordinates.firstOrNull() ?: watershedBounds?.center ?: return
            map.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    target,
                    adjustedZoom,
                ),
            )
        } else {
            val fallbackTarget = coordinates.firstOrNull() ?: watershedBounds?.center ?: return
            map.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    fallbackTarget,
                    coordinates.takeIf { it.isNotEmpty() }?.let(::preferredZoom) ?: 10.0,
                ),
            )
        }
    }

    /**
     * Frames everything inside the room left by the controls, as close as [FIT_MAX_ZOOM]. MapLibre
     * fits the zoom to that room but centres the camera on the area, so the centre is moved here by
     * half the difference of the opposite margins.
     */
    private fun fitCameraClear(
        map: MapLibreMap,
        coordinates: List<LatLng>,
        watershedBounds: LatLngBounds?,
        padding: MapFitPadding,
        animate: Boolean,
    ) {
        val density = context.resources.displayMetrics.density
        val all = coordinates + listOfNotNull(watershedBounds?.northEast, watershedBounds?.southWest)
        val bounds = if (all.distinct().size > 1) LatLngBounds.Builder().apply { all.forEach(::include) }.build() else null
        val center = bounds?.center ?: all.first()
        val zoom = bounds?.let {
            map.getCameraForLatLngBounds(
                it,
                intArrayOf(
                    (padding.start * density).roundToInt(),
                    (padding.top * density).roundToInt(),
                    (padding.end * density).roundToInt(),
                    (padding.bottom * density).roundToInt(),
                ),
            )?.zoom
        }?.let { minOf(it, FIT_MAX_ZOOM) } ?: FIT_SINGLE_POINT_ZOOM
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(clearCenter(center, zoom, padding))
                .zoom(zoom)
                .bearing(0.0)
                .build(),
        )
        runCatching {
            if (animate) map.animateCamera(update, BOUNDS_ANIMATION_MS) else map.moveCamera(update)
        }.onFailure { throwable -> Log.e(TAG, "Unable to frame the map", throwable) }
    }

    /** Frames the points, tracks and watershed again (the "back to the canyon" button). */
    private fun maybeRefit() {
        val map = map ?: return
        if (fitRequestId == 0 || fitRequestId == lastFitRequestId) return
        lastFitRequestId = fitRequestId
        didFitCamera = true
        fitCamera(
            map = map,
            coordinates = canyonCoordinates() + pointCoordinates() + trackCoordinates(),
            watershedBounds = watershedBounds.takeIf { showWatershed && !watershedGeometryJson.isNullOrBlank() },
            animate = true,
        )
    }

    private fun preferredZoom(coordinates: List<LatLng>): Double {
        if (coordinates.size <= 1) return 14.5

        val latitudes = coordinates.map { it.latitude }
        val longitudes = coordinates.map { it.longitude }
        val maxSpan = maxOf(
            (latitudes.maxOrNull() ?: 0.0) - (latitudes.minOrNull() ?: 0.0),
            (longitudes.maxOrNull() ?: 0.0) - (longitudes.minOrNull() ?: 0.0),
        )

        return when {
            maxSpan < 0.003 -> 14.3
            maxSpan < 0.008 -> 13.3
            maxSpan < 0.02 -> 12.2
            maxSpan < 0.05 -> 11.2
            maxSpan < 0.12 -> 10.2
            else -> 8.8
        }
    }

    private fun buildFitDataSignature(
        markers: List<CanyonSummary>,
        watershedBounds: LatLngBounds?,
        watershedGeometryJson: String?,
        showWatershed: Boolean,
    ): Int {
        var result = 17
        markers.sortedBy { it.id }.forEach { canyon ->
            result = 31 * result + canyon.id
            result = 31 * result + canyon.latitude.coordinateHash()
            result = 31 * result + canyon.longitude.coordinateHash()
        }
        result = 31 * result + showWatershed.hashCode()
        if (showWatershed && !watershedGeometryJson.isNullOrBlank()) {
            result = 31 * result + watershedGeometryJson.hashCode()
            result = 31 * result + (watershedBounds?.toSignatureHash() ?: 0)
        }
        return result
    }

    private fun maybeFocusOnLocation() {
        val map = map ?: return
        val latitude = userLatitude ?: return
        val longitude = userLongitude ?: return

        if (userTrackingMode != UserTrackingMode.NONE) {
            val bearing = when (userTrackingMode) {
                UserTrackingMode.LOCATION -> 0.0
                UserTrackingMode.HEADING -> userBearingDegrees ?: map.cameraPosition.bearing
                UserTrackingMode.NONE -> map.cameraPosition.bearing
            }
            val signature = listOf(
                latitude.coordinateHash(),
                longitude.coordinateHash(),
                bearing.roundToInt(),
                userTrackingMode.ordinal,
            ).fold(17) { result, value -> 31 * result + value }
            if (signature == lastFollowSignature) return

            lastFollowSignature = signature
            didFitCamera = true
            map.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(latitude, longitude))
                        .zoom(maxOf(map.cameraPosition.zoom, locationFocusZoom))
                        .bearing(bearing)
                        .build(),
                ),
                350,
            )
            return
        }

        if (focusLocationRequestId == 0 || focusLocationRequestId == lastFocusedLocationRequestId) return

        lastFocusedLocationRequestId = focusLocationRequestId
        didFitCamera = true
        map.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(latitude, longitude), locationFocusZoom),
            500,
        )
    }

    private fun maybeResetNorth() {
        val map = map ?: return
        if (resetNorthRequestId == 0 || resetNorthRequestId == lastResetNorthRequestId) return

        val camera = map.cameraPosition
        val target = camera.target ?: return
        lastResetNorthRequestId = resetNorthRequestId
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(target)
                    .zoom(camera.zoom)
                    .tilt(camera.tilt)
                    .bearing(0.0)
                    .build(),
            ),
            250,
        )
    }

    private fun restoreCamera(map: MapLibreMap): Boolean {
        val cameraState = persistedCameraState ?: return false
        map.moveCamera(
            CameraUpdateFactory.newLatLngZoom(
                LatLng(cameraState.latitude, cameraState.longitude),
                cameraState.zoom,
            ),
        )
        return true
    }

    private fun dispatchVisibleBounds(map: MapLibreMap) {
        runCatching {
            map.projection.visibleRegion.latLngBounds
        }.getOrNull()?.let(onVisibleBoundsChanged)

        map.cameraPosition.target?.let { target ->
            onCameraChanged(
                MapCameraState(
                    latitude = target.latitude,
                    longitude = target.longitude,
                    zoom = map.cameraPosition.zoom,
                ),
            )
        }
    }

    private fun buildRenderSignature(
        markers: List<CanyonSummary>,
        userLatitude: Double?,
        userLongitude: Double?,
        userBearingDegrees: Double?,
        userTrackingMode: UserTrackingMode,
        clusterMarkers: Boolean,
        watershedGeometryJson: String?,
        showWatershed: Boolean,
    ): Int {
        var result = 17
        result = 31 * result + clusterMarkers.hashCode()
        markers.sortedBy { it.id }.forEach { canyon ->
            result = 31 * result + canyon.id
            result = 31 * result + canyon.latitude.coordinateHash()
            result = 31 * result + canyon.longitude.coordinateHash()
            result = 31 * result + (canyon.markerType?.ordinal ?: -1)
            result = 31 * result + (canyon.interet?.times(100)?.roundToInt() ?: -1)
        }
        result = 31 * result + userLatitude.coordinateHash()
        result = 31 * result + userLongitude.coordinateHash()
        result = 31 * result + userBearingDegrees.coordinateHash()
        result = 31 * result + userTrackingMode.ordinal
        result = 31 * result + showWatershed.hashCode()
        if (showWatershed && !watershedGeometryJson.isNullOrBlank()) {
            result = 31 * result + watershedGeometryJson.hashCode()
        }
        return result
    }

    private fun updateTracks(style: Style) {
        ensureTrackStyle(style)
        val source = style.getSource(TRACK_SOURCE_ID) as? GeoJsonSource ?: return
        runCatching {
            source.setGeoJson(buildTrackGeoJson(trackLines))
        }.onFailure { throwable ->
            Log.e(TAG, "Unable to update the tracks", throwable)
            source.setGeoJson(EMPTY_GEOJSON)
        }
    }

    private fun updatePoints(style: Style, force: Boolean) {
        if (points.isEmpty() && style.getSource(POINT_SOURCE_ID) == null) return
        val density = context.resources.displayMetrics.density
        ensurePointStyle(style, density)
        val labels = points.map { it.id to it.label }
        if (force || labels != lastPointLabels) {
            addPointLabelImages(style, points, density)
            lastPointLabels = labels
        }
        val source = style.getSource(POINT_SOURCE_ID) as? GeoJsonSource ?: return
        runCatching {
            source.setGeoJson(buildPointGeoJson(points, selectedPointId))
        }.onFailure { throwable ->
            Log.e(TAG, "Unable to update the points", throwable)
        }
    }

    /** The point under a tap, the closest one when several are within reach. */
    private fun pointAt(map: MapLibreMap, latLng: LatLng): Int? {
        if (points.isEmpty()) return null
        val screen = map.projection.toScreenLocation(latLng)
        val reach = POINT_TAP_RADIUS_DP * context.resources.displayMetrics.density
        val box = android.graphics.RectF(screen.x - reach, screen.y - reach, screen.x + reach, screen.y + reach)
        val ids = runCatching { map.queryRenderedFeatures(box, POINT_MARKER_LAYER_ID) }.getOrDefault(emptyList())
            .mapNotNull { feature -> feature.getNumberProperty(PROPERTY_POINT_ID)?.toInt() }
            .toSet()
        return points.filter { it.id in ids }.minByOrNull { point ->
            val at = map.projection.toScreenLocation(LatLng(point.latitude, point.longitude))
            (at.x - screen.x) * (at.x - screen.x) + (at.y - screen.y) * (at.y - screen.y)
        }?.id
    }

    private fun pointCoordinates(): List<LatLng> = points.map { LatLng(it.latitude, it.longitude) }

    private fun updateWatershed(style: Style) {
        ensureWatershedStyle(style)
        val source = style.getSource(WATERSHED_SOURCE_ID) as? GeoJsonSource ?: return
        val geoJson = if (showWatershed && !watershedGeometryJson.isNullOrBlank()) {
            toFeatureGeoJson(watershedGeometryJson!!)
        } else {
            EMPTY_GEOJSON
        }
        runCatching {
            source.setGeoJson(geoJson)
        }.onFailure { throwable ->
            Log.e(TAG, "Unable to update watershed polygon", throwable)
            source.setGeoJson(EMPTY_GEOJSON)
        }
    }

    /** The two corners of the box of the tracks shown: the first view frames them with the points. */
    private fun trackCoordinates(): List<LatLng> {
        val points = trackLines.flatMap { line -> line.segments.flatten() }
        if (points.isEmpty()) return emptyList()
        return listOf(
            LatLng(points.minOf { it.latitude }, points.minOf { it.longitude }),
            LatLng(points.maxOf { it.latitude }, points.maxOf { it.longitude }),
        )
    }

    private fun canyonCoordinates(): List<LatLng> {
        return markers.mapNotNull { canyon ->
            val latitude = canyon.latitude ?: return@mapNotNull null
            val longitude = canyon.longitude ?: return@mapNotNull null
            LatLng(latitude, longitude)
        }
    }

    private fun buildAnnotationMarkers(): List<AnnotationMarker> {
        return buildList {
            markers.forEach { canyon ->
                val latitude = canyon.latitude ?: return@forEach
                val longitude = canyon.longitude ?: return@forEach
                add(AnnotationMarker.Canyon(canyon, latitude, longitude))
            }
            val currentUserLatitude = userLatitude
            val currentUserLongitude = userLongitude
            if (currentUserLatitude != null && currentUserLongitude != null) {
                add(
                    AnnotationMarker.User(
                        latitude = currentUserLatitude,
                        longitude = currentUserLongitude,
                        // Annotation icons are screen-aligned: keep the arrow up while the map follows heading.
                        bearingDegrees = when (userTrackingMode) {
                            UserTrackingMode.NONE -> null
                            UserTrackingMode.LOCATION -> userBearingDegrees
                            UserTrackingMode.HEADING -> 0.0
                        },
                    ),
                )
            }
        }
    }
}

/**
 * The compass and the attribution icon, child views of MapLibre, sit near the sides of the screen:
 * their bounds are kept from the system back gesture, as Modifier.excludeFromBackGesture() does for
 * the Compose buttons. Updated on every layout of the map, so new margins are followed.
 */
private fun MapView.excludeMapControlsFromBackGesture() {
    val controls = children
        .filter { it.visibility != View.GONE && (it is CompassView || it is ImageView) }
        .map { Rect(it.left, it.top, it.right, it.bottom) }
        .toList()
    if (controls != ViewCompat.getSystemGestureExclusionRects(this)) {
        ViewCompat.setSystemGestureExclusionRects(this, controls)
    }
}

/**
 * The camera centre that shows [center] in the middle of the room left by [padding] (north up):
 * metres per dp at [zoom], then degrees, one ground metre being the same on screen both ways.
 */
internal fun clearCenter(center: LatLng, zoom: Double, padding: MapFitPadding): LatLng {
    val meters = metersPerDp(center.latitude, zoom)
    val rightDp = (padding.start - padding.end) / 2.0
    val downDp = (padding.top - padding.bottom) / 2.0
    return LatLng(
        center.latitude + downDp * meters / METERS_PER_DEGREE_LATITUDE,
        center.longitude - rightDp * meters / (METERS_PER_DEGREE_LONGITUDE * cos(Math.toRadians(center.latitude))),
    )
}

private const val METERS_PER_DEGREE_LATITUDE = 110_574.0
private const val METERS_PER_DEGREE_LONGITUDE = 111_320.0

/** Left, top, right, bottom margins in pixels for an attribution placed at the top start. */
private fun attributionMargins(topMargin: Dp, density: Float): IntArray = intArrayOf(
    (ATTRIBUTION_START_MARGIN.value * density).roundToInt(),
    (topMargin.value * density).roundToInt(),
    0,
    0,
)

private val ATTRIBUTION_START_MARGIN = 12.dp

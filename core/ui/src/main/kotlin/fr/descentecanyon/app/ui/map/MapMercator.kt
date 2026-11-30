package fr.descentecanyon.app.ui.map

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds

/*
 * The Web Mercator plane as MapLibre draws it, north up: x and y run from 0 to 1 across the world
 * (y from north to south), and the world is WORLD_TILE_DP dp wide at zoom 0, twice as wide at each
 * level. Exact from one canyon to a continent, where a ground distance per dp is not.
 */

private const val MAX_MERCATOR_LATITUDE = 85.051128779806

internal fun mercatorX(longitude: Double): Double = (longitude + 180.0) / 360.0

internal fun mercatorY(latitude: Double): Double {
    val radians = latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE) * PI / 180.0
    return (1.0 - ln(tan(PI / 4.0 + radians / 2.0)) / PI) / 2.0
}

internal fun mercatorLongitude(x: Double): Double = x * 360.0 - 180.0

internal fun mercatorLatitude(y: Double): Double = atan(sinh(PI * (1.0 - 2.0 * y))) * 180.0 / PI

/**
 * The camera centre that shows the area from [south]-[west] to [north]-[east] in the middle of the
 * room left by margins over the map's edges (in dp) at [zoom], north up. MapLibre fits the zoom to
 * that room but centres the area on the screen: with a taller margin at the bottom (the results
 * sheet and the tab bar) than at the top, the southern canyons went under the sheet.
 */
internal fun clearAreaCenter(
    south: Double,
    west: Double,
    north: Double,
    east: Double,
    zoom: Double,
    topDp: Double,
    bottomDp: Double,
    leftDp: Double,
    rightDp: Double,
): LatLng {
    val worldDp = WORLD_TILE_DP * 2.0.pow(zoom)
    val x = (mercatorX(west) + mercatorX(east)) / 2.0 - (leftDp - rightDp) / 2.0 / worldDp
    val y = (mercatorY(north) + mercatorY(south)) / 2.0 - (topDp - bottomDp) / 2.0 / worldDp
    return LatLng(mercatorLatitude(y), mercatorLongitude(x))
}

/**
 * The margins [first] and [second] at both ends of a side of the map [size] pixels long, shrunk
 * together when they would leave less than a third of it (a phone in landscape, under the
 * controls): the area shown then stays readable, partly under them, rather than a dot.
 */
internal fun fitMargins(size: Int, first: Int, second: Int): Pair<Int, Int> {
    val total = first + second
    val maxTotal = size - size / 3
    if (total <= maxTotal || total <= 0) return first to second
    val scale = maxTotal.coerceAtLeast(0).toDouble() / total
    return (first * scale).roundToInt() to (second * scale).roundToInt()
}

/**
 * The part of a map's [visible] area (north up) that the controls over its edges leave clear,
 * margins in pixels for a map [widthPx] by [heightPx]: where a canyon can actually be seen. The
 * whole [visible] area while the map has no size.
 */
fun clearPartOf(visible: LatLngBounds, widthPx: Int, heightPx: Int, topPx: Int, bottomPx: Int, sidesPx: Int): LatLngBounds {
    if (widthPx <= 0 || heightPx <= 0) return visible
    val (top, bottom) = fitMargins(heightPx, topPx, bottomPx)
    val (left, right) = fitMargins(widthPx, sidesPx, sidesPx)
    val northY = mercatorY(visible.latitudeNorth)
    val spanY = mercatorY(visible.latitudeSouth) - northY
    val west = visible.longitudeWest
    val spanX = (visible.longitudeEast - west).let { if (it < 0) it + 360.0 else it }
    return LatLngBounds.from(
        mercatorLatitude(northY + spanY * top / heightPx),
        west + spanX * (widthPx - right) / widthPx,
        mercatorLatitude(northY + spanY * (heightPx - bottom) / heightPx),
        west + spanX * left / widthPx,
    )
}

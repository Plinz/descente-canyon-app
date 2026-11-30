package fr.descentecanyon.app.ui.map

import kotlin.math.log2
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds

class MapMercatorTest {

    @Test
    fun `a latitude comes back from the mercator plane`() {
        listOf(-60.0, -0.5, 0.0, 37.1, 44.45, 70.0).forEach { latitude ->
            assertEquals(latitude, mercatorLatitude(mercatorY(latitude)), 1e-9)
        }
        assertEquals(0.5, mercatorY(0.0), 1e-12)
        assertEquals(8.68, mercatorLongitude(mercatorX(8.68)), 1e-9)
    }

    @Test
    fun `the canyons of a search fill the room between the controls, not the middle of the screen`() {
        // "rio sec": from Seco (Granada) up to Secco (Genova), on a phone 400 x 860 dp whose
        // controls cover 180 dp at the top and the results sheet and the tab bar 230 dp at the bottom.
        val south = 37.03
        val north = 44.46
        val west = -3.7
        val east = 8.68
        val heightDp = 860.0
        val topDp = 180.0
        val bottomDp = 230.0
        // The zoom MapLibre gives to fit that room: the area is exactly as tall as it.
        val zoom = log2((heightDp - topDp - bottomDp) / ((mercatorY(south) - mercatorY(north)) * WORLD_TILE_DP))

        val camera = clearAreaCenter(south, west, north, east, zoom, topDp, bottomDp, leftDp = 32.0, rightDp = 32.0)

        assertEquals(topDp, screenY(north, camera, zoom, heightDp), 1e-6)
        assertEquals(heightDp - bottomDp, screenY(south, camera, zoom, heightDp), 1e-6)
        // Centred on the area itself, the southern canyons went 25 dp under the sheet.
        val centred = LatLng(mercatorLatitude((mercatorY(north) + mercatorY(south)) / 2), (west + east) / 2)
        assertEquals(heightDp - bottomDp + 25.0, screenY(south, centred, zoom, heightDp), 1e-6)
    }

    @Test
    fun `equal margins keep the middle of the area on the mercator plane`() {
        val camera = clearAreaCenter(37.0, -3.7, 44.5, 8.7, zoom = 5.0, 100.0, 100.0, 32.0, 32.0)

        assertEquals(2.5, camera.longitude, 1e-9)
        // Not the mean of the latitudes: the north of the area is drawn larger.
        assertEquals(mercatorLatitude((mercatorY(37.0) + mercatorY(44.5)) / 2), camera.latitude, 1e-9)
        assertTrue(camera.latitude > 40.75)
    }

    @Test
    fun `margins that leave less than a third of the map shrink together`() {
        assertEquals(400 to 600, fitMargins(size = 2_340, first = 400, second = 600))
        // A phone in landscape: 1 000 px of controls over a 1 080 px tall map.
        val (top, bottom) = fitMargins(size = 1_080, first = 600, second = 400)
        assertEquals(1_080 / 3, 1_080 - top - bottom)
        assertEquals(1.5, top.toDouble() / bottom, 0.01)
        assertEquals(0 to 0, fitMargins(size = 0, first = 100, second = 100))
    }

    @Test
    fun `the clear part of the map leaves out what the controls cover`() {
        val visible = LatLngBounds.from(46.0, 8.0, 43.0, 5.0)

        assertEquals(visible, clearPartOf(visible, widthPx = 0, heightPx = 0, topPx = 100, bottomPx = 100, sidesPx = 10))
        val clear = clearPartOf(visible, widthPx = 1_000, heightPx = 2_000, topPx = 500, bottomPx = 400, sidesPx = 100)

        assertEquals(5.3, clear.longitudeWest, 1e-9)
        assertEquals(7.7, clear.longitudeEast, 1e-9)
        val northY = mercatorY(46.0)
        val spanY = mercatorY(43.0) - northY
        assertEquals(0.25, (mercatorY(clear.latitudeNorth) - northY) / spanY, 1e-9)
        assertEquals(0.8, (mercatorY(clear.latitudeSouth) - northY) / spanY, 1e-9)
    }

    /** Where [latitude] is drawn, in dp from the top, with the camera on [camera] at [zoom]. */
    private fun screenY(latitude: Double, camera: LatLng, zoom: Double, heightDp: Double): Double =
        heightDp / 2 + (mercatorY(latitude) - mercatorY(camera.latitude)) * WORLD_TILE_DP * 2.0.pow(zoom)
}

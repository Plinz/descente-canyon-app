package fr.descentecanyon.app.map.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapLibreOfflineMapsTest {

    @Test
    fun `the area takes every point and the margin around them`() {
        val bounds = MapLibreOfflineMaps.areaBounds(listOf(42.25 to -0.28, 42.27 to -0.26))!!

        // 3 km is 0.027 degrees of latitude, and 0.036 degrees of longitude at 42 degrees north.
        assertEquals(42.25 - 0.027, bounds.south, 0.001)
        assertEquals(42.27 + 0.027, bounds.north, 0.001)
        assertEquals(-0.28 - 0.036, bounds.west, 0.001)
        assertEquals(-0.26 + 0.036, bounds.east, 0.001)
    }

    @Test
    fun `no point, no area`() {
        assertNull(MapLibreOfflineMaps.areaBounds(emptyList()))
    }

    @Test
    fun `the download style sits next to the tiles, over https only`() {
        assertEquals(
            "https://dc-app.fr/tiles/offline-style.json",
            MapLibreOfflineMaps.downloadStyleUrlFor("https://dc-app.fr/tiles/base/{z}/{x}/{y}.pbf"),
        )
        assertNull(MapLibreOfflineMaps.downloadStyleUrlFor("file:///data/tiles/base/{z}/{x}/{y}.pbf"))
        assertNull(MapLibreOfflineMaps.downloadStyleUrlFor("https://tile.opentopomap.org/{z}/{x}/{y}.png"))
    }

    @Test
    fun `region metadata keeps the canyon, the kind and a name with separators`() {
        val metadata = AreaMetadata(2815, "Huevo; aval", forOuting = true)

        val decoded = AreaMetadata.decode(metadata.encode())

        assertEquals(metadata, decoded)
        assertTrue(AreaMetadata.decode("dc1;12;m;Maglia".toByteArray())!!.let { !it.forOuting && it.canyonId == 12 })
        assertNull(AreaMetadata.decode("other region".toByteArray()))
        assertNull(AreaMetadata.decode(null))
    }
}

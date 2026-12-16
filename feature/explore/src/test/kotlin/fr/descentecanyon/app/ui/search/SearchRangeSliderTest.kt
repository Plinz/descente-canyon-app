package fr.descentecanyon.app.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchRangeSliderTest {
    private val stops = (1..7).toList()
    private val format = { value: Int -> "V$value" }

    @Test
    fun missingBoundsPutTheThumbsAtTheEnds() {
        assertEquals(0f..6f, rangePositions(stops, null, null))
        assertEquals(0f..3f, rangePositions(stops, null, 4))
        assertEquals(2f..6f, rangePositions(stops, 3, null))
    }

    @Test
    fun aThumbAtAnEndSetsNoBound() {
        assertEquals(null to null, rangeBounds(stops, 0f..6f))
        assertEquals(null to 4, rangeBounds(stops, 0f..3f))
        assertEquals(3 to null, rangeBounds(stops, 2f..6f))
        assertEquals(3 to 5, rangeBounds(stops, 2f..4f))
    }

    @Test
    fun bothThumbsOnTheSameStopKeepThatValueOnly() {
        assertEquals(4 to 4, rangeBounds(stops, 3f..3f))
        assertEquals("V4", rangeSummary(stops, 3f..3f, format))
    }

    @Test
    fun theSummarySaysOnlyTheBoundsThatFilter() {
        assertNull(rangeSummary(stops, 0f..6f, format))
        assertEquals("≤ V4", rangeSummary(stops, 0f..3f, format))
        assertEquals("≥ V3", rangeSummary(stops, 2f..6f, format))
        assertEquals("V3 – V5", rangeSummary(stops, 2f..4f, format))
    }
}

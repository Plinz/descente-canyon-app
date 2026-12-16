package fr.descentecanyon.app.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DcBadgeColorsTest {
    @Test
    fun `text on a solid flow pill keeps 4,5 to 1 in both themes`() {
        listOf(DcLightColors, DcDarkColors).forEach { theme ->
            with(theme) { listOf(flowDry, flowTrickle, flowGood, flowHigh, flowVeryHigh, flowFlood, flowUnknown) }.forEach { fill ->
                val ratio = contrast(fill, dcContentColorOn(fill))
                assertTrue("$fill: $ratio", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun `the grade colour follows the verticality figure`() {
        with(DcLightColors) {
            assertEquals(gradeEasy, gradeColor("v1a1I"))
            assertEquals(gradeEasy, gradeColor("v2a1II"))
            assertEquals(gradeModerate, gradeColor(" V3a3III "))
            assertEquals(gradeHard, gradeColor("v4a3III"))
            assertEquals(gradeVeryHard, gradeColor("v5a5III"))
            assertEquals(gradeExtreme, gradeColor("v6a3IV"))
            assertEquals(gradeExtreme, gradeColor("v7a4V"))
            assertNull(gradeColor(""))
            assertNull(gradeColor("?"))
        }
    }

    private fun contrast(first: Color, second: Color): Float {
        val (light, dark) = listOf(first.luminance(), second.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }
}

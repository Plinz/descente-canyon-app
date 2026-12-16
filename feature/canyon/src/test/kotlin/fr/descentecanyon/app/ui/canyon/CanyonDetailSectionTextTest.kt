package fr.descentecanyon.app.ui.canyon

import org.junit.Assert.assertEquals
import org.junit.Test

class CanyonDetailSectionTextTest {

    @Test
    fun `several blank lines become one, even holding spaces`() {
        assertEquals(
            "Drevenne.\n\nParking aval\n\nParking amont",
            normalizeSectionText("Drevenne.\r\n\r\n \r\n\u00a0\r\n\r\nParking aval<br />\n<br>\n<br/>Parking amont"),
        )
    }

    @Test
    fun `single line breaks, lists and indents stay`() {
        val text = "Sorties :\n\n- rive droite\n  - sente raide"

        assertEquals(text, normalizeSectionText(text))
    }

    @Test
    fun `blank lines around the text are dropped`() {
        assertEquals("Pont", normalizeSectionText("\n\n\u00a0\nPont\n\n"))
    }
}

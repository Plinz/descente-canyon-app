package fr.descentecanyon.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlowZonePositionTest {

    private val dry = FlowZone(NiveauDebit.SEC, NiveauDebit.FILET, 0.0, 0.5)
    private val good = FlowZone(NiveauDebit.CORRECT, NiveauDebit.CORRECT, 0.5, 2.0)
    private val high = FlowZone(NiveauDebit.GROS, NiveauDebit.CRUE, 2.0, null)

    @Test
    fun `a flow falls in the zone it is in, the lower one at a limit`() {
        val zones = listOf(dry, good, high)

        assertEquals(ZonePosition.Within(dry), zones.positionOf(0.1))
        assertEquals(ZonePosition.Within(good), zones.positionOf(0.5))
        assertEquals(ZonePosition.Within(good), zones.positionOf(1.9))
        assertEquals(ZonePosition.Within(high), zones.positionOf(250.0))
    }

    @Test
    fun `beyond the first or the last zone nothing was reported`() {
        val partial =
            listOf(FlowZone(NiveauDebit.FILET, NiveauDebit.FILET, 0.3, 0.8), FlowZone(NiveauDebit.CORRECT, NiveauDebit.GROS, 0.8, 3.0))

        assertEquals(ZonePosition.Below(partial.first()), partial.positionOf(0.1))
        assertEquals(ZonePosition.Above(partial.last()), partial.positionOf(9.0))
    }

    @Test
    fun `without zones there is no position`() {
        assertNull(emptyList<FlowZone>().positionOf(1.0))
    }
}

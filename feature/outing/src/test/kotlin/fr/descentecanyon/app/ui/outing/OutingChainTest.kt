package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.CanyonChain
import fr.descentecanyon.app.domain.model.CanyonLink
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingPhase
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutingChainTest {

    private val catalog = listOf(
        catalogItem(1, "Riolan", 43.95),
        catalogItem(2, "Riolan aval", 43.96),
        catalogItem(3, "Voisin", 44.05),
        catalogItem(4, "Loin", 44.9),
        catalogItem(5, "Sans position", null),
    )
    private val choices = OutingChoices(DAY, LocalTime.of(9, 0))

    @Test
    fun `without a name, the canyons around the last one are offered, nearest first`() {
        assertEquals(listOf(2, 3), canyonCandidates(catalog, "", listOf(1), emptyMap()).map { it.id })
        // Around the last canyon of the outing, those of the outing left out.
        assertEquals(listOf(3), canyonCandidates(catalog, "", listOf(1, 2), emptyMap()).map { it.id })
    }

    @Test
    fun `a name finds a canyon wherever it is, those without position last`() {
        assertEquals(listOf(4, 5), canyonCandidates(catalog, "n", listOf(1, 2, 3), emptyMap()).map { it.id })
        assertEquals(listOf(5), canyonCandidates(catalog, "SANS", listOf(1), emptyMap()).map { it.id })
    }

    @Test
    fun `the canyons the topos say follow come first, not those they forbid to go on to`() {
        val chains = mapOf(
            1 to listOf(CanyonChain(1, 4, CanyonChain.Way.STRAIGHT_ON), CanyonChain(1, 5, CanyonChain.Way.NOT_IN_STREAM)),
        )

        val candidates = canyonCandidates(catalog, "", listOf(1), chains)

        assertEquals(listOf(4, 2, 3), candidates.map { it.id })
        assertEquals(CanyonChain.Way.STRAIGHT_ON, candidates.first().chain?.way)
    }

    @Test
    fun `at most twenty canyons are offered`() {
        val many = (1..40).map { catalogItem(it, "Canyon $it", 43.95) }

        assertEquals(20, canyonCandidates(many, "", listOf(1), emptyMap()).size)
    }

    @Test
    fun `a canyon is added once, as far as the outing has room, with the way suggested`() {
        val far = CanyonCandidate(4, "Loin", "v3a3II", distanceKm = 12.0)

        val two = choices.withCanyonAdded(1, far)
        assertEquals(listOf(NextCanyon(4, "Loin", CanyonLink.BY_CAR)), two.nextCanyons)
        assertEquals(two, two.withCanyonAdded(1, far))
        assertEquals(two, two.withCanyonAdded(1, CanyonCandidate(1, "Riolan", "", 0.0)))

        val full = two.withCanyonAdded(1, CanyonCandidate(2, "Aval", "", 0.5)).withCanyonAdded(1, CanyonCandidate(3, "Voisin", "", 1.0))
        assertEquals(OutingChoices.MAX_CANYONS - 1, full.nextCanyons.size)
        assertEquals(full, full.withCanyonAdded(1, CanyonCandidate(5, "Trop", "", 0.1)))
        assertEquals(listOf(4, 3), full.withoutNextCanyon(1).nextCanyons.map { it.canyonId })
    }

    @Test
    fun `a step is adjusted on its canyon, and zero brings back the computed time`() {
        val chained = choices.copy(nextCanyons = listOf(NextCanyon(2, "Aval")))

        val adjusted = chained.withAdjustment(0, OutingPhase.DESCENT, 30).withAdjustment(1, OutingPhase.DESCENT, -15)

        assertEquals(mapOf(OutingPhase.DESCENT to 30), adjusted.adjustments)
        assertEquals(mapOf(OutingPhase.DESCENT to -15), adjusted.nextCanyons.single().adjustments)
        assertEquals(chained, adjusted.withAdjustment(0, OutingPhase.DESCENT, 0).withAdjustment(1, OutingPhase.DESCENT, 0))
    }

    @Test
    fun `another first canyon drops what belonged to the previous one`() {
        val kept = choices.copy(
            groupSize = 6,
            note = "Covoiturage",
            withShuttle = false,
            adjustments = mapOf(OutingPhase.DESCENT to 30),
            nextCanyons = listOf(NextCanyon(2, "Aval")),
        )

        assertEquals(choices.copy(groupSize = 6, note = "Covoiturage"), kept.forAnotherCanyon())
    }

    @Test
    fun `each next canyon is reached from the end of the one before`() {
        val first = detail(1, point(GeoPointType.PARKING_AMONT, 43.95), point(GeoPointType.PARKING_AVAL, 43.90))
        val second = detail(2, point(GeoPointType.PARKING_AMONT, 44.00))
        val chains = mapOf(2 to listOf(CanyonChain(2, 3, CanyonChain.Way.ON_FOOT, minutes = 25)))

        val states = nextCanyonStates(first, 1, listOf(NextCanyon(2, "Deux"), NextCanyon(3, "Trois")), mapOf(2 to second), chains)

        assertEquals(DriveTime.estimate(43.90, 6.9, 44.00, 6.9), states[0].drive)
        assertNull(states[0].chain)
        // The third one is not read: no drive, but what the topos say of the second to it is known.
        assertNull(states[1].detail)
        assertNull(states[1].drive)
        assertEquals(25, states[1].chain?.minutes)
    }

    @Test
    fun `the shuttle of the day adds up those of the sheets`() {
        assertNull(dayShuttle(listOf(detail(1).canyon, null, detail(2, shuttle = "néant").canyon)))
        assertEquals(6.5, dayShuttle(listOf(detail(1, shuttle = "4km").canyon, detail(2, shuttle = "2,5 km").canyon))!!.distanceKm, 0.0)
    }

    @Test
    fun `with a shuttle the cars meet at the end of the last canyon, else at the start of the first`() {
        val start = point(GeoPointType.PARKING_AMONT, 43.95)
        val firstEnd = point(GeoPointType.PARKING_AVAL, 43.90)
        val lastEnd = point(GeoPointType.PARKING_AVAL, 43.80)
        val first = detail(1, start, firstEnd)

        assertEquals(lastEnd, outingMeetingParking(first, detail(2, lastEnd), withShuttle = true))
        assertEquals(firstEnd, outingMeetingParking(first, detail(2), withShuttle = true))
        assertEquals(start, outingMeetingParking(first, detail(2, lastEnd), withShuttle = false))
    }
}

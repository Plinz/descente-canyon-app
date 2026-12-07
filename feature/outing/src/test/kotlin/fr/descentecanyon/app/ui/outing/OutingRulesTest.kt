package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingLink
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.ReceivedShare
import fr.descentecanyon.app.domain.model.SharedContent
import fr.descentecanyon.app.domain.model.SharedOuting
import fr.descentecanyon.app.domain.model.SharedOutingSummary
import fr.descentecanyon.app.domain.model.SharedPlace
import fr.descentecanyon.app.domain.model.Stay
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutingRulesTest {

    private val nine = LocalTime.of(9, 0)
    private val shared = SharedOuting(
        canyonId = 42,
        date = null,
        anchorTime = LocalTime.of(7, 30),
        groupSize = 6,
        groupLevel = GroupLevel.DISCOVERY,
        summary = SharedOutingSummary(listOf("Riolan")),
    )

    @Test
    fun `a day gone by is not kept`() {
        assertEquals(DAY, dayStillAhead(DAY, DAY))
        assertNull(dayStillAhead(DAY.minusDays(1), DAY))
        assertNull(dayStillAhead(null, DAY))
    }

    @Test
    fun `a link opens the outing added from it, else the one of the canyon that day`() {
        val sameDay = planned(choices = OutingChoices(DAY, nine), id = 1)
        val fromLink = planned(choices = OutingChoices(DAY.plusDays(2), nine, link = OutingLink("abc", 1, isOwn = false)), id = 2)
        val outings = listOf(sameDay, fromLink)

        assertEquals(fromLink, outings.outingOfLink(42, "abc", DAY))
        assertEquals(sameDay, outings.outingOfLink(42, "other", DAY))
        assertNull(outings.outingOfLink(42, null, null))
        assertNull(outings.outingOfLink(43, null, DAY))
    }

    @Test
    fun `a canyon opens its outing of the day asked, else its first one`() {
        val first = planned(choices = OutingChoices(DAY, nine), id = 1)
        val second = planned(choices = OutingChoices(DAY.plusDays(1), nine), id = 2)
        val outings = listOf(planned(canyonId = 43, id = 3), first, second)

        assertEquals(first, outings.outingOfCanyon(42, null))
        assertEquals(second, outings.outingOfCanyon(42, DAY.plusDays(1)))
        assertNull(outings.outingOfCanyon(42, DAY.plusDays(2)))
    }

    @Test
    fun `a link is followed for its newer versions, never this phone's own`() {
        val theirs = OutingLink("abc", 2, isOwn = false)
        val outing = planned(choices = OutingChoices(DAY, nine, link = theirs))

        assertEquals(theirs, outing.followedLink())
        assertNull(planned(choices = OutingChoices(DAY, nine, link = theirs.copy(isOwn = true))).followedLink())
        assertEquals(true, outing.holdsLinkVersion("abc", 2))
        assertEquals(false, outing.holdsLinkVersion("abc", 3))
        assertEquals(false, outing.holdsLinkVersion(null, 0))

        fun received(version: Int) = ReceivedShare("abc", version, SharedContent.Outing(shared))
        assertEquals(shared, received(3).newerOutingThan(theirs, 42))
        assertNull(received(2).newerOutingThan(theirs, 42))
        assertNull(received(3).newerOutingThan(theirs, 43))
    }

    @Test
    fun `a route takes the group of the link, at the time and from the place of a new outing`() {
        val initial = OutingChoices(DAY, nine).withPlace(7)

        val choices = shared.copy(meetAtPlace = true, place = SharedPlace("Gîte", 44.0, 6.8)).asRouteChoices(initial)

        assertEquals(DAY, choices.date)
        assertEquals(nine, choices.anchorTime)
        assertEquals(7L, choices.placeId)
        assertEquals(OutingAnchor.LEAVE_PLACE, choices.anchor)
        assertEquals(6, choices.groupSize)
        assertEquals(false, choices.meetAtPlace)
        assertNull(choices.timing)
    }

    @Test
    fun `a place of a link is the nearest of the phone's within 150 m`() {
        val near = Place("Près", 44.001, 6.8, id = 1)
        val nearer = Place("Plus près", 44.0005, 6.8, id = 2)
        val link = SharedPlace("Gîte", 44.0, 6.8)

        assertEquals(nearer, listOf(near, nearer).samePlaceAs(link))
        assertNull(listOf(Place("Loin", 44.002, 6.8, id = 3)).samePlaceAs(link))
    }

    @Test
    fun `an outing belongs to its stay while its day is in it`() {
        val stays = listOf(Stay(7, DAY, DAY.plusDays(2), id = 3))

        assertEquals(3L, stayIdFor(null, 3, stays, DAY))
        assertEquals(3L, stayIdFor(planned(stayId = 3), 0, stays, DAY.plusDays(2)))
        assertNull(stayIdFor(planned(stayId = 3), 0, stays, DAY.plusDays(3)))
        assertNull(stayIdFor(null, 0, stays, DAY))
        // A stay not read yet is trusted.
        assertEquals(9L, stayIdFor(null, 9, stays, DAY))
    }
}

package fr.descentecanyon.app.e2e.outing

import android.Manifest
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.testing.HiltAndroidTest
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonLink
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.e2e.BaseE2eTest
import fr.descentecanyon.app.e2e.fakes.FakePlaceSearchRepository
import fr.descentecanyon.app.ui.navigation.BottomNavItem
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * An outing is planned from the canyon page once confirmed, then found again from the home screen and
 * the list of outings; a second canyon is chained to it; a stay is made at a campsite found by its
 * name, and gets a canyon for one of its days, then another one in its place.
 */
@HiltAndroidTest
class OutingPlanE2ETest : BaseE2eTest() {

    @Before
    override fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = instrumentation.targetContext.packageName
        // Planning an outing asks for the notification permission and "Alarms and reminders": granted
        // beforehand, so that no dialog covers the screen (a back press would close it instead of leaving).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            instrumentation.uiAutomation.executeShellCommand("appops set --uid $packageName SCHEDULE_EXACT_ALARM allow")
                .let { output -> ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() } }
        }
        super.setUp()
    }

    @Test
    fun theCanyonPagePlansAnOutingWithItsGroupOnceConfirmed() {
        openRiolan()
        waitForTag(TestTags.DETAIL_PLAN_OUTING)
        // In the action bar of the page.
        composeRule.onNodeWithTag(TestTags.DETAIL_PLAN_OUTING).performSemanticsAction(SemanticsActions.OnClick)

        // The answer first: the key times are there before anything is chosen.
        waitForTag(TestTags.OUTING_SUMMARY)
        composeRule.onNodeWithTag(TestTags.OUTING_GROUP_ROW).performClick()
        waitForTag(TestTags.OUTING_GROUP_SIZE)
        composeRule.onNodeWithText(plural(R.plurals.outing_group_size, 4)).assertExists()
        composeRule.onNodeWithContentDescription(string(R.string.outing_group_more)).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(
                hasText(plural(R.plurals.outing_group_size, 5)),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        Espresso.pressBack()

        // Only shown until the outing is confirmed: there is no draft.
        composeRule.waitForIdle()
        assertTrue(runBlocking { outingRepository.observeAll().first().isEmpty() })

        waitForTag(TestTags.OUTING_ACTIVATE_BUTTON)
        composeRule.onNodeWithTag(TestTags.OUTING_ACTIVATE_BUTTON, useUnmergedTree = true).performClick()
        composeRule.waitUntil(10_000) { runBlocking { outingRepository.observeAll().first().isNotEmpty() } }
        val outing = runBlocking { outingRepository.observeAll().first().single() }
        assertEquals(101, outing.canyonId)
        assertEquals(5, outing.groupSize)
        // Walk start after 20 min at the parking (×1.15 for five people).
        assertEquals(
            Duration.ofMinutes(23),
            Duration.between(
                outing.choices!!.date.atTime(outing.choices!!.anchorTime).atZone(RIOLAN_ZONE).toInstant(),
                outing.start,
            ),
        )
        waitForTag(TestTags.OUTING_STATUS)
    }

    @Test
    fun aSecondCanyonIsChainedToTheOutingFromTheCanyonsAround() {
        openRiolan()
        waitForTag(TestTags.DETAIL_PLAN_OUTING)
        composeRule.onNodeWithTag(TestTags.DETAIL_PLAN_OUTING).performSemanticsAction(SemanticsActions.OnClick)

        waitForTag(TestTags.OUTING_CANYONS_ROW)
        composeRule.onNodeWithTag(TestTags.OUTING_CANYONS_ROW).performClick()
        waitForTag(TestTags.OUTING_ADD_CANYON)
        composeRule.onNodeWithTag(TestTags.OUTING_ADD_CANYON).performSemanticsAction(SemanticsActions.OnClick)
        // Aiglun, 13 km from the Riolan, is among the canyons around.
        waitForTag(TestTags.outingCanyonCandidate(102))
        composeRule.onNodeWithTag(TestTags.outingCanyonCandidate(102)).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.outingNextCanyon(0))
        // Straight on, on foot or by car, with what is counted between the two.
        waitForTag(TestTags.outingCanyonLink(0))

        // Confirmed, one outing of two canyons, reached by car.
        Espresso.pressBack()
        waitForTag(TestTags.OUTING_ACTIVATE_BUTTON)
        composeRule.onNodeWithTag(TestTags.OUTING_ACTIVATE_BUTTON, useUnmergedTree = true).performClick()
        composeRule.waitUntil(10_000) {
            runBlocking { outingRepository.observeAll().first().singleOrNull()?.canyonIds == listOf(101, 102) }
        }
        val outing = runBlocking { outingRepository.observeAll().first().single() }
        assertEquals("Riolan + Aiglun", outing.title)
        assertEquals(CanyonLink.BY_CAR, outing.choices?.nextCanyons?.single()?.link)
    }

    @Test
    fun anOutingIsPreparedFromTheOutingsTabWithoutTheCanyonPage() {
        openOutingsTab()
        composeRule.onNodeWithTag(TestTags.OUTINGS_NEW_OUTING, useUnmergedTree = true).performClick()

        // The search, to choose the canyon: it opens the plan in place of the search.
        waitForTag(TestTags.SEARCH_QUERY_FIELD)
        composeRule.onNodeWithTag(TestTags.SEARCH_QUERY_FIELD, useUnmergedTree = true).performTextInput("Riolan")
        waitForTag(TestTags.canyonCard(101))
        composeRule.onNodeWithTag(TestTags.canyonCard(101), useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.OUTING_SUMMARY)
        assertTrue(runBlocking { outingRepository.observeAll().first().isEmpty() })

        // Back from the plan: the Sorties tab, not the search.
        composeRule.onNodeWithContentDescription(string(R.string.back), useUnmergedTree = true).performClick()
        waitForTag(TestTags.OUTINGS_LIST)
        composeRule.onNodeWithTag(TestTags.OUTINGS_NEW_OUTING, useUnmergedTree = true).assertExists()
    }

    @Test
    fun aStayIsMadeAtACampsiteFoundByItsName() {
        val dayBefore = LocalDate.now()
        openOutingsTab()
        waitForTag(TestTags.OUTINGS_LIST)
        composeRule.onNodeWithTag(TestTags.OUTINGS_LIST).performScrollToNode(hasTestTag(TestTags.OUTINGS_NEW_STAY))
        composeRule.onNodeWithTag(TestTags.OUTINGS_NEW_STAY).performClick()
        waitForTag(TestTags.STAY_ADD_PLACE)
        composeRule.onNodeWithTag(TestTags.STAY_ADD_PLACE).performClick()

        // The campsite is found by its name, and the map moves to it.
        waitForTag(TestTags.PLACE_SEARCH)
        composeRule.onNodeWithTag(TestTags.PLACE_SEARCH).performTextInput("torrent")
        waitForTag(TestTags.PLACE_SEARCH_RESULTS)
        composeRule.onNodeWithText(FakePlaceSearchRepository.CAMPSITE.name).performClick()
        composeRule.onNodeWithTag(TestTags.PLACE_SAVE).performClick()
        composeRule.waitUntil(10_000) { runBlocking { placeRepository.observeAll().first().isNotEmpty() } }
        val place = runBlocking { placeRepository.observeAll().first().single() }
        assertEquals(FakePlaceSearchRepository.CAMPSITE.name, place.name)
        assertEquals(FakePlaceSearchRepository.CAMPSITE.latitude, place.latitude, 0.001)
        assertEquals(FakePlaceSearchRepository.CAMPSITE.longitude, place.longitude, 0.001)

        // The dates are one field: the calendar of a span of days.
        composeRule.onNodeWithTag(TestTags.STAY_DATES).performClick()
        waitForTag(TestTags.DATE_RANGE_CONFIRM)
        composeRule.onNodeWithTag(TestTags.DATE_RANGE_CONFIRM).performClick()
        composeRule.onNodeWithTag(TestTags.STAY_EDIT_SAVE).performClick()
        composeRule.waitUntil(10_000) { runBlocking { stayRepository.observeAll().first().isNotEmpty() } }
        val stay = runBlocking { stayRepository.observeAll().first().single() }
        assertEquals(place.id, stay.placeId)
        // From today (in the phone's days, which may have turned meanwhile), for the default length.
        assertTrue("${stay.start}", stay.start in dayBefore..LocalDate.now())
        assertEquals(stay.start.plusDays(Stay.DEFAULT_DAYS - 1), stay.end)
    }

    @Test
    fun leavingNowIsTheTimeOfNowInTheDepartureOfThePlan() {
        openRiolan()
        waitForTag(TestTags.DETAIL_PLAN_OUTING)
        composeRule.onNodeWithTag(TestTags.DETAIL_PLAN_OUTING).performSemanticsAction(SemanticsActions.OnClick)
        // With the times of the day, a tap away.
        waitForTag(TestTags.OUTING_SUMMARY)
        composeRule.onNodeWithTag(TestTags.OUTING_SUMMARY).performClick()
        waitForTag(TestTags.OUTING_DEPARTURE_ROW)
        composeRule.onNodeWithTag(TestTags.OUTING_DEPARTURE_ROW).performClick()
        waitForTag(TestTags.OUTING_DEPART_NOW)
        val dayBefore = LocalDate.now(RIOLAN_ZONE)
        composeRule.onNodeWithTag(TestTags.OUTING_DEPART_NOW).performClick()
        Espresso.pressBack()

        waitForTag(TestTags.OUTING_ACTIVATE_BUTTON)
        composeRule.onNodeWithTag(TestTags.OUTING_ACTIVATE_BUTTON, useUnmergedTree = true).performClick()
        composeRule.waitUntil(10_000) { runBlocking { outingRepository.observeAll().first().isNotEmpty() } }
        // Today in the Riolan's hours, which may have turned to the next day meanwhile.
        val date = runBlocking { outingRepository.observeAll().first().single().choices?.date }
        assertTrue("$date", date != null && date in dayBefore..LocalDate.now(RIOLAN_ZONE))
        // Under way at once: the main action is the return.
        waitForTag(TestTags.OUTING_END_BUTTON)
    }

    @Test
    fun aDoubtOnSiteSaysWhatToDoAndLetsTheGroupGiveUp() {
        // At the car park of the Riolan, before the start on foot.
        val now = ZonedDateTime.now(RIOLAN_ZONE)
        runBlocking {
            outingRepository.save(
                PlannedOuting(
                    canyonId = 101,
                    canyonName = "Riolan",
                    start = now.plusMinutes(10).toInstant(),
                    expectedBack = now.plusHours(3).toInstant(),
                    alertAt = now.plusHours(5).toInstant(),
                    choices = OutingChoices(date = now.toLocalDate(), anchorTime = now.toLocalTime().truncatedTo(ChronoUnit.MINUTES)),
                ),
            )
        }
        relaunchWith {}

        waitForTag(TestTags.HOME_UPCOMING_OUTINGS)
        composeRule.onNodeWithText(string(R.string.home_all_outings)).performClick()
        val id = runBlocking { outingRepository.observeAll().first().single().id }
        waitForTag(TestTags.outingRow(id))
        composeRule.onNodeWithTag(TestTags.outingRow(id), useUnmergedTree = true).performClick()

        waitForTag(TestTags.OUTING_DECISION)
        composeRule.onNodeWithTag(TestTags.OUTING_DECISION).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.decisionDoubt("HIGH_WATER"))
        // Nothing touched, nothing concluded.
        assertTrue(composeRule.onAllNodes(hasTestTag(TestTags.DECISION_GIVE_UP)).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag(TestTags.decisionDoubt("HIGH_WATER")).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.DECISION_GIVE_UP)
        composeRule.onNodeWithTag(TestTags.DECISION_GIVE_UP).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText(string(R.string.outing_delete_action)).performClick()
        composeRule.waitUntil(10_000) { runBlocking { outingRepository.observeAll().first().isEmpty() } }
    }

    @Test
    fun aPlannedOutingIsFoundFromTheHomeScreenAndTheListOfOutings() {
        val start = Instant.now().plus(Duration.ofDays(1))
        val id = runBlocking {
            outingRepository.save(
                PlannedOuting(
                    canyonId = 101,
                    canyonName = "Riolan",
                    start = start,
                    expectedBack = start.plus(Duration.ofHours(3)),
                    alertAt = start.plus(Duration.ofHours(5)),
                    groupSize = 6,
                    choices = OutingChoices(
                        date = start.atZone(RIOLAN_ZONE).toLocalDate(),
                        anchorTime = LocalTime.of(9, 0),
                        groupSize = 6,
                    ),
                ),
            )
        }
        relaunchWith {}

        waitForTag(TestTags.HOME_UPCOMING_OUTINGS)
        composeRule.onNodeWithText(string(R.string.home_all_outings)).performClick()
        waitForTag(TestTags.outingRow(id))
        composeRule.onNodeWithTag(TestTags.outingRow(id), useUnmergedTree = true).performClick()

        waitForTag(TestTags.OUTING_STATUS)
        composeRule.onNodeWithText(plural(R.plurals.outing_people_short, 6)).assertExists()
    }

    @Test
    fun aDayOfAStayGetsACanyonFromTheCanyonsAround() {
        val today = LocalDate.now()
        val stayId = runBlocking {
            val place = placeRepository.save(Place("Camping du Riolan", 43.86, 6.78))
            stayRepository.save(Stay(place, today, today.plusDays(3)))
        }
        // A day still to come in the canyon's hours too, whatever the phone's zone and time: planned, not under way.
        val day = today.plusDays(2)

        openOutingsTab()

        waitForTag(TestTags.stayRow(stayId))
        composeRule.onNodeWithTag(TestTags.stayRow(stayId), useUnmergedTree = true).performClick()
        waitForTag(TestTags.STAY_LIST)
        composeRule.onNodeWithTag(TestTags.STAY_LIST).performScrollToNode(hasTestTag(TestTags.stayChoose(day.toString())))
        composeRule.onNodeWithTag(TestTags.stayChoose(day.toString()), useUnmergedTree = true).performClick()

        // The search, around the campsite: a canyon opens its sheet, which plans it for that day.
        waitForTag(TestTags.SEARCH_STAY_DAY)
        waitForTag(TestTags.canyonCard(101))
        composeRule.onNodeWithTag(TestTags.canyonCard(101), useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.DETAIL_LIST)
        assertTrue(runBlocking { outingRepository.observeAll().first().isEmpty() })
        planFromTheSheet()

        // The canyon is planned at once for that day of the stay.
        waitForTag(TestTags.OUTING_SUMMARY)
        composeRule.waitUntil(10_000) { runBlocking { outingRepository.observeAll().first().isNotEmpty() } }
        val outing = runBlocking { outingRepository.observeAll().first().single() }
        assertEquals(stayId, outing.stayId)
        assertEquals(day, outing.choices?.date)

        // Its sheet is one tap away from the plan, and back is the plan again.
        composeRule.onNodeWithTag(TestTags.OUTING_OPEN_SHEET, useUnmergedTree = true).performClick()
        waitForTag(TestTags.DETAIL_LIST)
        Espresso.pressBack()
        waitForTag(TestTags.OUTING_SUMMARY)

        // Back to the stay, the search and the sheet left: the day shows its canyon.
        Espresso.pressBack()
        waitForTag(TestTags.STAY_LIST)
        composeRule.onNodeWithTag(TestTags.STAY_LIST).performScrollToNode(hasTestTag(TestTags.outingRow(outing.id)))
        assertTrue(composeRule.onAllNodes(hasTestTag(TestTags.outingRow(outing.id))).fetchSemanticsNodes().isNotEmpty())

        // Another canyon that day: the outing stays, with the canyon picked in place of the first one.
        composeRule.onNodeWithTag(TestTags.stayOutingMenu(outing.id), useUnmergedTree = true).performClick()
        composeRule.onNodeWithText(string(R.string.stay_outing_change)).performClick()
        waitForTag(TestTags.canyonCard(102))
        composeRule.onNodeWithTag(TestTags.canyonCard(102), useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.DETAIL_LIST)
        planFromTheSheet()
        waitForTag(TestTags.OUTING_SUMMARY)
        composeRule.waitUntil(10_000) { runBlocking { outingRepository.observeAll().first().singleOrNull()?.canyonId == 102 } }
        val changed = runBlocking { outingRepository.observeAll().first().single() }
        assertEquals(outing.id, changed.id)
        assertEquals(day, changed.choices?.date)
    }

    @Test
    fun theStayUnderWayIsOneTapFromTheHomeScreen() {
        val today = LocalDate.now()
        val stayId = runBlocking {
            val place = placeRepository.save(Place("Camping du Riolan", 43.86, 6.78))
            stayRepository.save(Stay(place, today.minusDays(1), today.plusDays(2)))
        }

        waitForTag(TestTags.HOME_STAY)
        composeRule.onNodeWithTag(TestTags.HOME_STAY, useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.STAY_LIST)
        // Today's card: its canyon to choose, or the one done if the logbook has one today.
        composeRule.onNodeWithTag(TestTags.STAY_LIST).performScrollToNode(hasTestTag(TestTags.stayDay(today.toString())))
        assertTrue(runBlocking { stayRepository.get(stayId) } != null)
    }

    /** "Prévoir pour …" on the canyon page opened from the search of a day of a stay. */
    private fun planFromTheSheet() {
        waitForTag(TestTags.DETAIL_PLAN_OUTING)
        // The page runs under the bottom bar: on a small screen (CI) a tap could hit the bar.
        composeRule.onNodeWithTag(TestTags.DETAIL_PLAN_OUTING).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun openRiolan() {
        waitForTag(TestTags.HOME_QUICK_SEARCH)
        composeRule.onNodeWithTag(TestTags.HOME_QUICK_SEARCH, useUnmergedTree = true).performClick()
        waitForTag(TestTags.SEARCH_QUERY_FIELD)
        composeRule.onNodeWithTag(TestTags.SEARCH_QUERY_FIELD, useUnmergedTree = true).performTextInput("Riolan")
        waitForTag(TestTags.canyonCard(101))
        composeRule.onNodeWithTag(TestTags.canyonCard(101), useUnmergedTree = true).performClick()
        waitForTag(TestTags.DETAIL_LIST)
    }

    private fun plural(resId: Int, count: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(resId, count, count)

    private companion object {
        /** The Riolan's hours: an outing is planned in its canyon's zone, whatever the phone's (UTC on the emulators). */
        val RIOLAN_ZONE: ZoneId = ZoneId.of("Europe/Paris")
    }

    /** The Sorties tab, from the bottom bar. */
    private fun openOutingsTab() {
        waitForTag(TestTags.bottomNavItem(BottomNavItem.OUTINGS.name))
        composeRule.onNodeWithTag(TestTags.bottomNavItem(BottomNavItem.OUTINGS.name), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TestTags.OUTINGS_LIST)
        // Its buttons come once the outings are read: the proposals when there is none.
        waitForTag(TestTags.OUTINGS_NEW_OUTING)
    }
}

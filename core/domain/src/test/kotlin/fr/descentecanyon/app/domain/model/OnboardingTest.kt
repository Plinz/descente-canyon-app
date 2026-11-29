package fr.descentecanyon.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {

    @Test
    fun `one hint at a time, each once, none closed in the same visit, none when disabled`() {
        // Composed in any order: the plan comes first anyway.
        val onScreen = listOf(Hint.CANYON_REPORT, Hint.CANYON_PLAN)

        assertEquals(Hint.CANYON_PLAN, currentHint(onScreen, seen = emptySet(), blocked = emptySet(), enabled = true))
        // The first one closed: the second waits for another visit of the page.
        assertNull(currentHint(onScreen, seen = setOf(Hint.CANYON_PLAN), blocked = onScreen.toSet(), enabled = true))
        assertEquals(Hint.CANYON_REPORT, currentHint(onScreen, seen = setOf(Hint.CANYON_PLAN), blocked = emptySet(), enabled = true))
        assertNull(currentHint(onScreen, seen = onScreen.toSet(), blocked = emptySet(), enabled = true))
        assertNull(currentHint(onScreen, seen = emptySet(), blocked = emptySet(), enabled = false))
    }

    @Test
    fun `a new install gets the welcome, an update the news, nothing before it is decided`() {
        assertNull(OnboardingState().pendingTour)
        assertNull(OnboardingState(welcomeDone = false, whatsNewSeen = 0).pendingTour)

        assertEquals(Tour.WELCOME, OnboardingState(isSetUp = true, welcomeDone = false).pendingTour)
        assertEquals(Tour.WHATS_NEW, OnboardingState(isSetUp = true, whatsNewSeen = 0).pendingTour)
        // The news card of 3.2 seen: the new app is told all the same.
        assertEquals(Tour.WHATS_NEW, OnboardingState(isSetUp = true, whatsNewSeen = 1).pendingTour)
        assertNull(OnboardingState(isSetUp = true).pendingTour)
    }

    @Test
    fun `the welcome tells the whole app, the news what changed, the account page only without an account`() {
        val welcome = tourPages(Tour.WELCOME, whatsNewSeen = OnboardingState.WHATS_NEW_VERSION, connected = false)
        assertEquals(TourPage.WELCOME, welcome.first())
        assertEquals(TourPage.ACCOUNT, welcome.last())
        assertTrue(TourPage.CANYON_MAP in welcome && TourPage.HOME_FEED in welcome && TourPage.ZONE in welcome)
        assertFalse(welcome.any { it.name.startsWith("NEW_") })
        assertFalse(TourPage.ACCOUNT in tourPages(Tour.WELCOME, whatsNewSeen = 2, connected = true))

        val news = tourPages(Tour.WHATS_NEW, whatsNewSeen = 0, connected = false)
        assertEquals(TourPage.NEW_NAVIGATION, news.first())
        assertTrue(TourPage.CANYON_MAP in news && TourPage.HOME_FEED in news)
        assertFalse(TourPage.ZONE in news)
        assertEquals(news, tourPages(Tour.WHATS_NEW, whatsNewSeen = 1, connected = false))
        assertEquals(news - TourPage.ACCOUNT, tourPages(Tour.WHATS_NEW, whatsNewSeen = 1, connected = true))
        assertEquals(emptyList<TourPage>(), tourPages(Tour.WHATS_NEW, whatsNewSeen = OnboardingState.WHATS_NEW_VERSION, connected = false))
    }
}

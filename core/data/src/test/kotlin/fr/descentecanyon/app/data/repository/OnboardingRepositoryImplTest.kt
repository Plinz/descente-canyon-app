package fr.descentecanyon.app.data.repository

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.OnboardingState
import fr.descentecanyon.app.domain.model.Tour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class OnboardingRepositoryImplTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `a new install is decided once, and what is seen is kept for the next opening`() {
        val repository = OnboardingRepositoryImpl(context)
        repository.setUp(freshInstall = true)
        // Decided once: an update afterwards changes nothing.
        repository.setUp(freshInstall = false)
        assertEquals(Tour.WELCOME, repository.state.value.pendingTour)

        repository.completeTour(Tour.WELCOME, coveredHints = setOf(Hint.HOME_FEED))
        repository.markHintSeen(Hint.CANYON_PLAN)

        val reopened = OnboardingRepositoryImpl(context).state.value
        // The welcome over, no news of the same version afterwards.
        assertNull(reopened.pendingTour)
        assertEquals(setOf(Hint.HOME_FEED, Hint.CANYON_PLAN), reopened.seenHints)
    }

    @Test
    fun `an update is told the news once, and the hints can be seen again`() {
        val repository = OnboardingRepositoryImpl(context)
        repository.setUp(freshInstall = false)
        assertEquals(Tour.WHATS_NEW, repository.state.value.pendingTour)

        repository.markHintSeen(Hint.EXPLORE_MODE)
        repository.completeTour(Tour.WHATS_NEW)
        assertNull(repository.state.value.pendingTour)
        assertEquals(OnboardingState.WHATS_NEW_VERSION, repository.state.value.whatsNewSeen)
        assertEquals(setOf(Hint.EXPLORE_MODE), repository.state.value.seenHints)

        repository.replayHints()
        assertEquals(emptySet<Hint>(), repository.state.value.seenHints)

        repository.skipAll()
        assertNull(repository.state.value.pendingTour)
        assertEquals(Hint.entries.toSet(), repository.state.value.seenHints)
    }

    @Test
    fun `the news card of an older version seen, the news of the new app come all the same`() {
        context.getSharedPreferences("onboarding", 0).edit()
            .putBoolean("set_up", true)
            .putBoolean("welcome_done", true)
            .putInt("whats_new_seen", 1)
            .putStringSet("steps_done", setOf("OPEN_CANYON"))
            .commit()
        val repository = OnboardingRepositoryImpl(context)
        assertEquals(Tour.WHATS_NEW, repository.state.value.pendingTour)

        repository.completeTour(Tour.WHATS_NEW)
        assertNull(context.getSharedPreferences("onboarding", 0).getStringSet("steps_done", null))
    }
}

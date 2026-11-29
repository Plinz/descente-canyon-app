package fr.descentecanyon.app.domain.repository

import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.OnboardingState
import fr.descentecanyon.app.domain.model.Tour
import kotlinx.coroutines.flow.StateFlow

/** What the user has seen of the onboarding, kept on the phone; read at once, so the first screen is the right one. */
interface OnboardingRepository {
    val state: StateFlow<OnboardingState>

    /** Once: a [freshInstall] gets the welcome, an update the news of this release. */
    fun setUp(freshInstall: Boolean)

    /** [tour] seen, to its end or skipped; the hints of the pages seen ([coveredHints]) are not needed any more. */
    fun completeTour(tour: Tour, coveredHints: Set<Hint> = emptySet())

    fun markHintSeen(hint: Hint)

    /** "Revoir les astuces": every hint again. */
    fun replayHints()

    /** Everything seen, nothing shown (E2E tests). */
    fun skipAll()
}

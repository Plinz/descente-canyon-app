package fr.descentecanyon.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.OnboardingState
import fr.descentecanyon.app.domain.model.Tour
import fr.descentecanyon.app.domain.repository.OnboardingRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The onboarding in its own preferences file: read once at start, written as it goes. */
@Singleton
class OnboardingRepositoryImpl @Inject constructor(@param:ApplicationContext private val context: Context) : OnboardingRepository {

    private val prefs: SharedPreferences by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val mutableState by lazy { MutableStateFlow(read()) }

    override val state: StateFlow<OnboardingState> get() = mutableState.asStateFlow()

    override fun setUp(freshInstall: Boolean) {
        if (mutableState.value.isSetUp) return
        write {
            putBoolean(KEY_SET_UP, true)
            putBoolean(KEY_WELCOME_DONE, !freshInstall)
            // A new install has nothing to compare with: the news are for those who update.
            putInt(KEY_WHATS_NEW_SEEN, if (freshInstall) OnboardingState.WHATS_NEW_VERSION else 0)
        }
    }

    override fun completeTour(tour: Tour, coveredHints: Set<Hint>) = write {
        // The welcome tells the app as it is now: its news are known too.
        if (tour == Tour.WELCOME) putBoolean(KEY_WELCOME_DONE, true)
        putInt(KEY_WHATS_NEW_SEEN, OnboardingState.WHATS_NEW_VERSION)
        val seen = mutableState.value.seenHints + coveredHints
        putStringSet(KEY_SEEN_HINTS, seen.mapTo(mutableSetOf()) { it.name })
        // The "Premiers pas" card of 3.2 to 3.4, replaced by the welcome.
        remove(LEGACY_KEY_STEPS_DONE)
        remove(LEGACY_KEY_FIRST_STEPS_DISMISSED)
    }

    override fun markHintSeen(hint: Hint) {
        if (hint in mutableState.value.seenHints) return
        write { putStringSet(KEY_SEEN_HINTS, (mutableState.value.seenHints + hint).mapTo(mutableSetOf()) { it.name }) }
    }

    override fun replayHints() = write { remove(KEY_SEEN_HINTS) }

    override fun skipAll() = write {
        putBoolean(KEY_SET_UP, true)
        putBoolean(KEY_WELCOME_DONE, true)
        putInt(KEY_WHATS_NEW_SEEN, OnboardingState.WHATS_NEW_VERSION)
        putStringSet(KEY_SEEN_HINTS, Hint.entries.mapTo(mutableSetOf()) { it.name })
    }

    /** Written at once in memory (the file follows), so the next screen already sees it. */
    private fun write(change: SharedPreferences.Editor.() -> Unit) {
        prefs.edit(action = change)
        mutableState.value = read()
    }

    private fun read(): OnboardingState = OnboardingState(
        isSetUp = prefs.getBoolean(KEY_SET_UP, false),
        welcomeDone = prefs.getBoolean(KEY_WELCOME_DONE, true),
        seenHints = prefs.getStringSet(KEY_SEEN_HINTS, null).orEmpty()
            .mapNotNull { name -> Hint.entries.firstOrNull { it.name == name } }
            .toSet(),
        whatsNewSeen = prefs.getInt(KEY_WHATS_NEW_SEEN, OnboardingState.WHATS_NEW_VERSION),
    )

    private companion object {
        const val PREFS = "onboarding"
        const val KEY_SET_UP = "set_up"
        const val KEY_WELCOME_DONE = "welcome_done"
        const val KEY_SEEN_HINTS = "seen_hints"
        const val KEY_WHATS_NEW_SEEN = "whats_new_seen"
        const val LEGACY_KEY_STEPS_DONE = "steps_done"
        const val LEGACY_KEY_FIRST_STEPS_DISMISSED = "first_steps_dismissed"
    }
}

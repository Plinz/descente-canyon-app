package fr.descentecanyon.app.ui.debit

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.AuthState
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.ContributorIdentity
import fr.descentecanyon.app.domain.model.DebitSubmissionStatus
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.LogbookSource
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.ObservationType
import fr.descentecanyon.app.domain.model.WaterTemperature
import fr.descentecanyon.app.domain.repository.AuthRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitSubmissionRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.usecase.SubmitDebitUseCase
import fr.descentecanyon.app.testutil.FakePreferencesRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import fr.descentecanyon.app.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DebitFormViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val authStateFlow = MutableStateFlow<AuthState>(AuthState.Disconnected)
    private val authRepository = mockk<AuthRepository>()
    private val debitSubmissionRepository = mockk<DebitSubmissionRepository>()
    private val preferences = FakePreferencesRepository()
    private val canyonRepository = mockk<CanyonRepository> {
        coEvery { getCanyonSummaries(any()) } returns listOf(
            CanyonSummary(id = 2186, nom = "Riolan", pays = "France", departement = "Alpes-Maritimes", cotation = "v4a4III", url = ""),
        )
    }
    private val logbookRepository = mockk<LogbookRepository> { coEvery { record(any()) } returns true }
    private val submitDebitUseCase = SubmitDebitUseCase(debitSubmissionRepository, logbookRepository, canyonRepository)

    private val online = MutableStateFlow(true)
    private val connectivityObserver = object : ConnectivityObserver {
        override fun observe() = online

        override fun isCurrentlyOnline() = online.value
    }

    private fun createViewModel(savedStateHandle: SavedStateHandle = SavedStateHandle(mapOf("canyonId" to 2186))) = DebitFormViewModel(
        savedStateHandle = savedStateHandle,
        authRepository = authRepository,
        submitDebitUseCase = submitDebitUseCase,
        debitSubmissionRepository = debitSubmissionRepository,
        preferencesRepository = preferences,
        canyonRepository = canyonRepository,
        connectivityObserver = connectivityObserver,
    )

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the form names the canyon reported on`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals("Riolan", viewModel.uiState.value.canyonName)
        assertEquals("Alpes-Maritimes · France", viewModel.uiState.value.canyonPlace)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `what was typed survives the app being stopped in the background`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        val savedState = SavedStateHandle(mapOf("canyonId" to 2186))
        val first = createViewModel(savedState)
        first.onObservationDateSelected(LocalDate.of(2026, 10, 17))
        first.onObservationTypeChanged(ObservationType.PARCOURU)
        first.onDebitLevelChanged(NiveauDebit.GROS)
        first.onWaterTemperatureChanged(WaterTemperature.FROIDE)
        first.onCommentChanged("Rappel de 25 m arrosé")
        advanceUntilIdle()

        val restored = createViewModel(savedState).uiState.value

        assertEquals(LocalDate.of(2026, 10, 17), restored.observationDate)
        assertEquals(ObservationType.PARCOURU, restored.observationType)
        assertEquals(NiveauDebit.GROS, restored.debitLevel)
        assertEquals(WaterTemperature.FROIDE, restored.waterTemperature)
        assertEquals("Rappel de 25 m arrosé", restored.comment)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a report opened for an outing already logged takes its day and nothing else`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)

        // Older routes carried the descent and the flow: they are not read any more.
        val state = createViewModel(
            SavedStateHandle(mapOf("canyonId" to 2186, "date" to "2026-08-12", "descended" to true, "level" to "GROS")),
        ).uiState.value

        assertEquals(LocalDate.of(2026, 8, 12), state.observationDate)
        assertNull(state.observationType)
        assertNull(state.debitLevel)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a complete report is read once more and nothing is sent before the confirmation`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.success(DebitSubmissionStatus.SUBMITTED)
        val viewModel = createViewModel()
        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.CORRECT)

        viewModel.requestSubmit()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isConfirming)
        coVerify(exactly = 0) { debitSubmissionRepository.submit(any()) }

        viewModel.cancelConfirmation()
        viewModel.confirmSubmit()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isConfirming)
        coVerify(exactly = 0) { debitSubmissionRepository.submit(any()) }

        viewModel.requestSubmit()
        viewModel.confirmSubmit()
        advanceUntilIdle()

        coVerify(exactly = 1) { debitSubmissionRepository.submit(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `an incomplete report is not offered for confirmation`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        val viewModel = createViewModel()
        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)

        viewModel.requestSubmit()

        val state = viewModel.uiState.value
        assertFalse(state.isConfirming)
        assertEquals(listOf(DebitFormField.LEVEL), state.missingFields)
        assertEquals(UiText.res(R.string.field_required), state.errorOf(DebitFormField.LEVEL))
        assertNull(state.errorOf(DebitFormField.TYPE))
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `each missing field says so once the send was asked, in the order of the form`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Nothing is red before the person tried to send.
        assertTrue(DebitFormField.entries.all { viewModel.uiState.value.errorOf(it) == null })

        viewModel.requestSubmit()
        assertEquals(DebitFormField.entries, viewModel.uiState.value.missingFields)
        assertEquals(1, viewModel.uiState.value.refusedCount)
        assertTrue(DebitFormField.entries.all { viewModel.uiState.value.errorOf(it) == UiText.res(R.string.field_required) })

        // An answer takes its error away; asked again, the form goes to the next one.
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        assertNull(viewModel.uiState.value.errorOf(DebitFormField.TYPE))
        viewModel.requestSubmit()
        assertEquals(DebitFormField.LEVEL, viewModel.uiState.value.missingFields.first())
        assertEquals(2, viewModel.uiState.value.refusedCount)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a report of a descent also logs the outing, but not the flow nor the comments`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.success(DebitSubmissionStatus.SUBMITTED)
        val viewModel = createViewModel()
        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationDateSelected(LocalDate.of(2026, 8, 12))
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.CORRECT)
        viewModel.onPersonalCommentChanged("Avec Paul, corde 2x40")

        viewModel.submitConfirmed()
        advanceUntilIdle()

        coVerify {
            logbookRepository.record(
                LogbookEntry(
                    canyonId = 2186,
                    canyonName = "Riolan",
                    date = LocalDate.of(2026, 8, 12),
                    source = LogbookSource.REPORT,
                ),
            )
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a flow only looked at is not logged as an outing`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.success(DebitSubmissionStatus.SUBMITTED)
        val viewModel = createViewModel()
        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationTypeChanged(ObservationType.NON_PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.SEC)

        viewModel.submitConfirmed()
        advanceUntilIdle()

        coVerify(exactly = 0) { logbookRepository.record(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `connected auth pre-fills observer name`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        val viewModel = createViewModel()

        authStateFlow.value = AuthState.Connected("antoine")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isConnected)
        assertEquals("antoine", viewModel.uiState.value.observerName)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `submit emits queued offline message`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(1)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.success(DebitSubmissionStatus.QUEUED_OFFLINE)
        val viewModel = createViewModel()

        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.CORRECT)
        viewModel.submitConfirmed()
        advanceUntilIdle()

        assertEquals(UiText.res(R.string.debit_submission_saved_offline), viewModel.uiState.value.transientMessage)
        assertEquals(DebitSubmissionStatus.QUEUED_OFFLINE, viewModel.uiState.value.lastSubmissionStatus)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `an anonymous report with an invalid e-mail is not sent`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        val viewModel = createViewModel()
        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example")
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.CORRECT)

        viewModel.submitConfirmed()
        advanceUntilIdle()

        assertEquals(UiText.res(R.string.debit_observer_email_invalid), viewModel.uiState.value.errorOf(DebitFormField.EMAIL))
        coVerify(exactly = 0) { debitSubmissionRepository.submit(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a second tap while sending does not send the report twice`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.success(DebitSubmissionStatus.SUBMITTED)
        val viewModel = createViewModel()
        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.CORRECT)

        viewModel.submitConfirmed()
        viewModel.submitConfirmed()
        advanceUntilIdle()

        coVerify(exactly = 1) { debitSubmissionRepository.submit(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `submit requires explicit observation type and debit`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.success(DebitSubmissionStatus.SUBMITTED)
        val viewModel = createViewModel()

        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.submitConfirmed()
        advanceUntilIdle()

        assertEquals(DebitFormField.TYPE, viewModel.uiState.value.missingFields.first())

        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.submitConfirmed()
        advanceUntilIdle()

        assertEquals(DebitFormField.LEVEL, viewModel.uiState.value.missingFields.first())
        coVerify(exactly = 0) { debitSubmissionRepository.submit(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `anonymous form is prefilled with the identity of the last report`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        preferences.contributorIdentity = ContributorIdentity("Antoine", "antoine@example.com")

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals("Antoine", viewModel.uiState.value.observerName)
        assertEquals("antoine@example.com", viewModel.uiState.value.observerEmail)
        // Known already: the form folds it into one line, after what was seen.
        assertTrue(viewModel.uiState.value.hasRememberedIdentity)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the form knows when the report would wait for the network`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)

        val viewModel = createViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isOnline)
        assertFalse(viewModel.uiState.value.hasRememberedIdentity)

        online.value = false
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isOnline)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `logged in user keeps the account name instead of the remembered identity`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        preferences.contributorIdentity = ContributorIdentity("Antoine", "antoine@example.com")
        authStateFlow.value = AuthState.Connected("plinz")

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals("plinz", viewModel.uiState.value.observerName)
        assertEquals("", viewModel.uiState.value.observerEmail)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `anonymous report remembers the identity for the next one`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.success(DebitSubmissionStatus.SUBMITTED)
        val viewModel = createViewModel()

        viewModel.onObserverNameChanged(" Antoine ")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.CORRECT)
        viewModel.submitConfirmed()
        advanceUntilIdle()

        assertEquals(ContributorIdentity("Antoine", "antoine@example.com"), preferences.contributorIdentity)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `failed report does not change the remembered identity`() = runTest {
        every { authRepository.authState } returns authStateFlow
        every { debitSubmissionRepository.observePendingCount() } returns flowOf(0)
        coEvery { debitSubmissionRepository.submit(any()) } returns Result.failure(IllegalStateException("boom"))
        val viewModel = createViewModel()

        viewModel.onObserverNameChanged("Antoine")
        viewModel.onObserverEmailChanged("antoine@example.com")
        viewModel.onObservationTypeChanged(ObservationType.PARCOURU)
        viewModel.onDebitLevelChanged(NiveauDebit.CORRECT)
        viewModel.submitConfirmed()
        advanceUntilIdle()

        assertEquals(null, preferences.contributorIdentity)
    }
}

/** The two taps of a report: "Relire et publier", then "Publier". */
private fun DebitFormViewModel.submitConfirmed() {
    requestSubmit()
    confirmSubmit()
}

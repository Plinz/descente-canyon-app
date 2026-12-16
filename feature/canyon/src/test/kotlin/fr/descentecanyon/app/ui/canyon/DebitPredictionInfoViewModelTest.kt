package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.DebitPredictionInfoSummary
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import fr.descentecanyon.app.ui.common.toUiText
import io.mockk.coEvery
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DebitPredictionInfoViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<DebitPredictionRepository>()
    private val shown = ShownPredictions()

    private fun viewModel(canyonId: Int? = null) = DebitPredictionInfoViewModel(
        SavedStateHandle(listOfNotNull(canyonId?.let { "canyonId" to it }).toMap()),
        repository,
        shown,
    )

    @Test
    fun `loads until the model summary is there`() = runTest(mainDispatcherRule.dispatcher) {
        val summary = mockk<DebitPredictionInfoSummary>()
        coEvery { repository.getModelSummary() } returns Result.success(summary)

        val viewModel = viewModel()
        assertTrue(viewModel.uiState.value.isLoading)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(false, state.isLoading)
        assertSame(summary, state.summary)
        assertNull(state.error)
        assertNull(state.canyonPredictions)
    }

    @Test
    fun `a failure says why and ends the loading`() = runTest(mainDispatcherRule.dispatcher) {
        val failure = IOException("offline")
        coEvery { repository.getModelSummary() } returns Result.failure(failure)

        val viewModel = viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(false, state.isLoading)
        assertNull(state.summary)
        assertEquals(failure.toUiText(fallback = R.string.prediction_info_unavailable), state.error)
    }

    @Test
    fun `says what the estimate of the canyon page stands on`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { repository.getModelSummary() } returns Result.failure(IOException("offline"))
        val fromPage = mockk<CanyonDebitPredictions>()
        val fromPhone = mockk<CanyonDebitPredictions>()
        shown.put(42, fromPage)
        coEvery { repository.getCachedPredictions(43) } returns fromPhone

        val page = viewModel(42)
        val restored = viewModel(43)
        advanceUntilIdle()

        assertSame(fromPage, page.uiState.value.canyonPredictions)
        assertSame(fromPhone, restored.uiState.value.canyonPredictions)
    }
}

package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RiverInfoViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<DebitPredictionRepository>()
    private val shown = ShownPredictions()

    private fun flow(shownFlow: Double?) = mockk<MeasuredRiverFlow> { every { shownFlowM3s } returns shownFlow }

    private fun predictions(flow: MeasuredRiverFlow?) = mockk<CanyonDebitPredictions> { every { measuredFlow } returns flow }

    private fun viewModel(canyonId: Int? = 42) = RiverInfoViewModel(
        SavedStateHandle(listOfNotNull(canyonId?.let { "canyonId" to it }).toMap()),
        repository,
        shown,
    )

    @Test
    fun `the river of the page's own estimate is shown, without reading the cache`() = runTest(mainDispatcherRule.dispatcher) {
        val river = flow(1.2)
        shown.put(42, predictions(river))

        val viewModel = viewModel()
        assertNull(viewModel.river.value)
        advanceUntilIdle()

        assertSame(river, viewModel.river.value)
        coVerify(exactly = 0) { repository.getCachedPredictions(any()) }
    }

    @Test
    fun `after the process was killed the estimate kept on the phone gives the river`() = runTest(mainDispatcherRule.dispatcher) {
        val river = flow(0.4)
        coEvery { repository.getCachedPredictions(42) } returns predictions(river)

        val viewModel = viewModel()
        advanceUntilIdle()

        assertSame(river, viewModel.river.value)
    }

    @Test
    fun `no river without an estimate, a measure or a canyon`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { repository.getCachedPredictions(42) } returns null
        coEvery { repository.getCachedPredictions(43) } returns predictions(flow(null))

        val without = viewModel(42)
        val unmeasured = viewModel(43)
        val unknown = viewModel(canyonId = null)
        advanceUntilIdle()

        assertNull(without.river.value)
        assertNull(unmeasured.river.value)
        assertNull(unknown.river.value)
        coVerify(exactly = 2) { repository.getCachedPredictions(any()) }
    }
}

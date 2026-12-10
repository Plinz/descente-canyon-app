package fr.descentecanyon.app.ui.canyon

import fr.descentecanyon.app.domain.model.OfflineMapArea
import fr.descentecanyon.app.domain.repository.OfflineMapRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CanyonOfflineMapViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val available = MutableStateFlow(true)
    private val areas = MutableStateFlow(emptyList<OfflineMapArea>())
    private val offlineMaps = mockk<OfflineMapRepository>(relaxUnitFun = true) {
        every { observeAvailable() } returns available
        every { observeAreas() } returns areas
    }

    private fun area(canyonId: Int) = OfflineMapArea(
        canyonId = canyonId,
        name = "Canyon $canyonId",
        forOuting = false,
        sizeBytes = 1_000,
        progress = 1f,
        complete = true,
        failed = false,
    )

    @Test
    fun `nothing is offered before the repository answers, then its areas are shown`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = CanyonOfflineMapViewModel(offlineMaps)
        assertFalse(viewModel.available.value)
        assertEquals(emptyList<OfflineMapArea>(), viewModel.areas.value)

        backgroundScope.launch { viewModel.available.collect {} }
        backgroundScope.launch { viewModel.areas.collect {} }
        areas.value = listOf(area(42))
        advanceUntilIdle()

        assertTrue(viewModel.available.value)
        assertEquals(listOf(area(42)), viewModel.areas.value)
    }

    @Test
    fun `download and delete act on the canyon asked for`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { offlineMaps.saveCanyon(any()) } returns Result.success(Unit)
        val viewModel = CanyonOfflineMapViewModel(offlineMaps)

        viewModel.download(42)
        viewModel.delete(7)
        advanceUntilIdle()

        coVerify(exactly = 1) { offlineMaps.saveCanyon(42) }
        coVerify(exactly = 1) { offlineMaps.delete(7) }
    }

    @Test
    fun `a failed download leaves the areas as they are`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { offlineMaps.saveCanyon(any()) } returns Result.failure(IOException("offline"))
        areas.value = listOf(area(7))
        val viewModel = CanyonOfflineMapViewModel(offlineMaps)
        backgroundScope.launch { viewModel.areas.collect {} }

        viewModel.download(42)
        advanceUntilIdle()

        assertEquals(listOf(area(7)), viewModel.areas.value)
    }
}

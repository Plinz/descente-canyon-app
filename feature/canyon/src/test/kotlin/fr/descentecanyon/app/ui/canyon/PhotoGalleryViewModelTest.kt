package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.domain.model.CanyonPhoto
import fr.descentecanyon.app.domain.repository.PhotoRepository
import fr.descentecanyon.app.domain.usecase.DownloadPhotoForOfflineUseCase
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhotoGalleryViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val photos = listOf(1L, 2L, 3L).map { CanyonPhoto(id = it, canyonId = 42, url = "https://example.test/$it.jpg") }
    private val chosenHero = MutableStateFlow<String?>(null)
    private val repository = mockk<PhotoRepository>(relaxUnitFun = true) {
        every { observePhotos(42) } returns MutableStateFlow(photos)
        every { observeChosenHeroPhoto(42) } returns chosenHero
        coEvery { setChosenHeroPhoto(42, any()) } answers { chosenHero.value = secondArg() }
    }

    private fun TestScope.viewModel(initialPhotoId: Long = 0L): PhotoGalleryViewModel {
        val viewModel = PhotoGalleryViewModel(
            SavedStateHandle(mapOf("canyonId" to 42, "initialPhotoId" to initialPhotoId)),
            repository,
            DownloadPhotoForOfflineUseCase(repository),
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        return viewModel
    }

    @Test
    fun `loads, then opens on the photo asked for`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = viewModel(initialPhotoId = 2L)
        assertTrue(viewModel.uiState.value.isLoading)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals(photos, state.photos)
        assertEquals(1, state.currentIndex)
    }

    @Test
    fun `the page shown becomes the current photo`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.onPageChanged(2)
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.currentIndex)
    }

    @Test
    fun `a photo downloading is marked until the download ends, even failed, and not asked twice`() =
        runTest(mainDispatcherRule.dispatcher) {
            val download = CompletableDeferred<Result<String>>()
            coEvery { repository.downloadPhoto(1L) } coAnswers { download.await() }
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.downloadPhoto(1L)
            advanceUntilIdle()
            viewModel.downloadPhoto(1L)
            advanceUntilIdle()
            assertEquals(setOf(1L), viewModel.uiState.value.downloadingPhotoIds)

            download.complete(Result.failure(IOException("offline")))
            advanceUntilIdle()

            assertEquals(emptySet<Long>(), viewModel.uiState.value.downloadingPhotoIds)
            coVerify(exactly = 1) { repository.downloadPhoto(1L) }
        }

    @Test
    fun `a chosen photo goes to the top of the page, and the choice can be given back`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = viewModel()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isHeroChosenByUser)

        viewModel.setHeroPhoto(photos[2].url)
        advanceUntilIdle()
        assertEquals(photos[2].url, viewModel.uiState.value.heroPhotoUrl)
        assertTrue(viewModel.uiState.value.isHeroChosenByUser)

        viewModel.setHeroPhoto(null)
        advanceUntilIdle()
        assertEquals(photos[0].url, viewModel.uiState.value.heroPhotoUrl)
        assertFalse(viewModel.uiState.value.isHeroChosenByUser)
    }
}

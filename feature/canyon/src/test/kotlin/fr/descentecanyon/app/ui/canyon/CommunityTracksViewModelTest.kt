package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.AppServerState
import fr.descentecanyon.app.domain.model.CommunityTrack
import fr.descentecanyon.app.domain.model.CommunityTracks
import fr.descentecanyon.app.domain.model.TrackRole
import fr.descentecanyon.app.domain.model.TrackVote
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.CommunityTrackRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import fr.descentecanyon.app.ui.common.UiText
import fr.descentecanyon.app.ui.common.toUiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommunityTracksViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val track = mockk<CommunityTrack> {
        every { id } returns "t1"
        every { myVote } returns TrackVote.UP
    }
    private val tracks = CommunityTracks(canyonId = 42, tracks = listOf(track), fetchedAt = Instant.EPOCH)
    private val serverState = MutableStateFlow(mockk<AppServerState> { every { communityTracksAvailable } returns true })
    private val online = MutableStateFlow(true)
    private val appServer = mockk<AppServerRepository> { every { observeState() } returns serverState }
    private val connectivity = mockk<ConnectivityObserver> { every { observe() } returns online }
    private val repository = mockk<CommunityTrackRepository> {
        every { observeTracks(42) } returns MutableStateFlow(tracks)
        coEvery { refresh(42) } returns Result.success(tracks)
    }

    private fun TestScope.viewModel(): CommunityTracksViewModel {
        val viewModel = CommunityTracksViewModel(SavedStateHandle(mapOf("canyonId" to 42)), repository, appServer, connectivity)
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun `with the server on, the tracks are shown and refreshed once`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = viewModel()
        online.value = false
        advanceUntilIdle()
        online.value = true
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isAvailable)
        assertEquals(tracks, state.tracks)
        assertFalse(state.isLoading)
        assertFalse(state.loadFailed)
        coVerify(exactly = 1) { repository.refresh(42) }
    }

    @Test
    fun `offline, nothing is asked of the server`() = runTest(mainDispatcherRule.dispatcher) {
        online.value = false

        val viewModel = viewModel()

        assertFalse(viewModel.uiState.value.isOnline)
        coVerify(exactly = 0) { repository.refresh(any()) }
    }

    @Test
    fun `a failed refresh is told`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { repository.refresh(42) } returns Result.failure(IOException("down"))

        val viewModel = viewModel()

        assertTrue(viewModel.uiState.value.loadFailed)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `an upload says it was sent, and the message goes once read`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { repository.upload(42, TrackRole.RETURN, any()) } returns Result.success(track)
        val viewModel = viewModel()

        viewModel.upload(TrackRole.RETURN, byteArrayOf(1))
        advanceUntilIdle()
        assertEquals(UiText.res(R.string.track_uploaded), viewModel.uiState.value.message)
        assertFalse(viewModel.uiState.value.isUploading)

        viewModel.consumeMessage()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `a vote given again is withdrawn, and a refusal is told`() = runTest(mainDispatcherRule.dispatcher) {
        val failure = IOException("down")
        coEvery { repository.vote(track, TrackVote.NONE) } returns Result.failure(failure)
        val viewModel = viewModel()

        viewModel.vote(track, TrackVote.UP)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.vote(track, TrackVote.NONE) }
        assertEquals(failure.toUiText(connectivity = R.string.tracks_need_network), viewModel.uiState.value.message)
        assertEquals(emptySet<String>(), viewModel.uiState.value.busyTrackIds)
    }

    @Test
    fun `deleting says so`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { repository.delete(track) } returns Result.success(Unit)
        val viewModel = viewModel()

        viewModel.delete(track)
        advanceUntilIdle()

        assertEquals(UiText.res(R.string.track_deleted), viewModel.uiState.value.message)
        assertEquals(emptySet<String>(), viewModel.uiState.value.busyTrackIds)
    }
}

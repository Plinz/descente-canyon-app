package fr.descentecanyon.app.ui.home

import fr.descentecanyon.app.domain.model.AppServerState
import fr.descentecanyon.app.domain.model.ServerMessage
import fr.descentecanyon.app.domain.model.ServerMessageLevel
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerNoticesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val message = ServerMessage("incident", ServerMessageLevel.WARNING, mapOf("fr" to "Site en panne"))
    private val serverState = MutableStateFlow(AppServerState(isConfigured = true))
    private val repository = mockk<AppServerRepository>(relaxUnitFun = true) {
        every { observeState() } returns serverState
    }

    @Test
    fun `the messages and the update notice of an active server show`() = runTest {
        val viewModel = createViewModel()
        assertTrue(viewModel.state.value.isEmpty)

        serverState.value = AppServerState(isConfigured = true, updateRequired = true, messages = listOf(message))
        advanceUntilIdle()

        assertEquals(ServerNoticesState(updateRequired = true, messages = listOf(message)), viewModel.state.value)
    }

    @Test
    fun `nothing shows once the server is switched off, whatever it had said`() = runTest {
        serverState.value = AppServerState(isConfigured = true, updateRequired = true, messages = listOf(message))
        val viewModel = createViewModel()
        advanceUntilIdle()

        serverState.value = serverState.value.copy(isEnabled = false)
        advanceUntilIdle()

        assertTrue(viewModel.state.value.isEmpty)
    }

    @Test
    fun `hiding a message hides it on the server repository`() = runTest {
        val viewModel = createViewModel()

        viewModel.dismiss(message)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.dismissMessage("incident") }
    }

    /** The state is only read while a screen collects it. */
    private fun TestScope.createViewModel(): ServerNoticesViewModel {
        val viewModel = ServerNoticesViewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect() }
        return viewModel
    }
}

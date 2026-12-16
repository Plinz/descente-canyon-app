package fr.descentecanyon.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.model.ServerMessage
import fr.descentecanyon.app.domain.repository.AppServerRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ServerNoticesState(val updateRequired: Boolean = false, val messages: List<ServerMessage> = emptyList()) {
    val isEmpty: Boolean get() = !updateRequired && messages.isEmpty()
}

@HiltViewModel
class ServerNoticesViewModel @Inject constructor(private val repository: AppServerRepository) : ViewModel() {

    val state: StateFlow<ServerNoticesState> = repository.observeState()
        .map { server ->
            if (server.isActive) ServerNoticesState(server.updateRequired, server.messages) else ServerNoticesState()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ServerNoticesState())

    fun dismiss(message: ServerMessage) {
        viewModelScope.launch { repository.dismissMessage(message.id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

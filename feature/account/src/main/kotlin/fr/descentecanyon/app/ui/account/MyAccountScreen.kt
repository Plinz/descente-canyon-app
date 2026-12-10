package fr.descentecanyon.app.ui.account

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.domain.model.AuthState
import fr.descentecanyon.app.ui.auth.AuthViewModel
import fr.descentecanyon.app.ui.auth.LoginDialog
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding

/**
 * The "Moi" tab ("Mon espace"): the account, what is followed, the user's contributions, memos and
 * data, and the settings of the app. Outings and the logbook are in the Sorties tab.
 */
@Composable
fun MyAccountScreen(
    onOpenLogbook: (LogbookTab) -> Unit,
    onOpenMemberProfile: (String) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPendingDebits: () -> Unit = {},
    onOpenFeedback: () -> Unit = {},
    onProposeCanyon: () -> Unit = {},
    onOpenCanyon: (Int) -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: MyAccountViewModel = hiltViewModel(),
    authViewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val authState by authViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val contentWidth = rememberDcContentWidth(maxWidth = 720.dp)
    val horizontalPadding = rememberDcScreenHorizontalPadding()
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var editingIdentity by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    val message = state.message?.asString()
    LaunchedEffect(message) {
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.onMessageShown()
        }
    }
    val loginRequest = state.loginRequest
    LaunchedEffect(loginRequest) {
        if (loginRequest != null) {
            authViewModel.showMessage(loginRequest)
            showLogin = true
            viewModel.onLoginRequestHandled()
        }
    }
    LaunchedEffect(showLogin, authState.authState) {
        if (showLogin && authState.authState is AuthState.Connected) showLogin = false
    }

    val dataActions = rememberAccountDataActions(viewModel)

    if (showLogin) {
        LoginDialog(
            uiState = authState,
            onUsernameChanged = authViewModel::onUsernameChanged,
            onPasswordChanged = authViewModel::onPasswordChanged,
            onLogin = authViewModel::login,
            onLogout = authViewModel::logout,
            onDismiss = { showLogin = false },
        )
    }
    if (editingIdentity) {
        ContributorIdentityDialog(
            identity = state.contributorIdentity,
            onDismiss = { editingIdentity = false },
            onSave = { name, email ->
                viewModel.saveContributorIdentity(name, email)
                editingIdentity = false
            },
        )
    }
    if (confirmClear) {
        ClearDataDialog(
            onDismiss = { confirmClear = false },
            onConfirm = {
                viewModel.clearLogbookAndMemos()
                confirmClear = false
            },
        )
    }

    // A tab: above the bottom bar (the snackbar too), under the status bar.
    Scaffold(
        modifier = modifier.padding(bottom = contentPadding.calculateBottomPadding()),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = LocalDcColors.current.backgroundBase,
        contentWindowInsets = WindowInsets.statusBars,
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.TopCenter) {
            AccountList(
                state = state,
                dataActions = dataActions,
                onLogin = { showLogin = true },
                onLogout = authViewModel::logout,
                onOpenMemberProfile = onOpenMemberProfile,
                onImportFromSite = viewModel::importFromSite,
                onEditIdentity = { editingIdentity = true },
                onForgetIdentity = viewModel::clearContributorIdentity,
                onOpenNotifications = onOpenNotifications,
                onProposeCanyon = onProposeCanyon,
                onOpenCanyon = onOpenCanyon,
                onWithdraw = viewModel::withdrawProposal,
                onOpenPendingDebits = onOpenPendingDebits,
                onOpenFeedback = onOpenFeedback,
                onOpenLogbook = onOpenLogbook,
                onClearData = { confirmClear = true },
                onOpenSettings = onOpenSettings,
                modifier = Modifier.width(contentWidth),
                horizontalPadding = horizontalPadding,
            )
        }
    }
}

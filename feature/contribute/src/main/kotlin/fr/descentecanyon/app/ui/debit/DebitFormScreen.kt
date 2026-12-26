package fr.descentecanyon.app.ui.debit

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AuthState
import fr.descentecanyon.app.domain.model.DebitSubmissionStatus
import fr.descentecanyon.app.domain.model.ObservationType
import fr.descentecanyon.app.ui.auth.AuthViewModel
import fr.descentecanyon.app.ui.auth.LoginDialog
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.debitLevelColor
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.LocalDcSpacing
import fr.descentecanyon.app.ui.test.TestTags
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DebitFormScreen(
    onBackClick: () -> Unit,
    onSubmissionSuccess: () -> Unit = onBackClick,
    /** Closes the form once the report is stored for later sending. */
    onClose: () -> Unit = onBackClick,
    onOpenPendingDebits: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: DebitFormViewModel = hiltViewModel(),
    authViewModel: AuthViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val authUiState by authViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showLoginDialog by remember { mutableStateOf(false) }

    if (showLoginDialog) {
        LoginDialog(
            uiState = authUiState,
            onUsernameChanged = authViewModel::onUsernameChanged,
            onPasswordChanged = authViewModel::onPasswordChanged,
            onLogin = authViewModel::login,
            onLogout = authViewModel::logout,
            onDismiss = { showLoginDialog = false },
        )
    }

    DebitFormEffects(
        uiState = uiState,
        viewModel = viewModel,
        authViewModel = authViewModel,
        authState = authUiState.authState,
        snackbarHostState = snackbarHostState,
        showLoginDialog = showLoginDialog,
        onShowLoginDialogChange = { showLoginDialog = it },
        onSubmissionSuccess = onSubmissionSuccess,
        onClose = onClose,
    )

    if (uiState.isConfirming) {
        DebitConfirmationDialog(
            state = uiState,
            onConfirm = viewModel::confirmSubmit,
            onEdit = viewModel::cancelConfirmation,
        )
    }

    Scaffold(
        containerColor = LocalDcColors.current.backgroundBase,
        topBar = {
            CompactAppBar(
                title = stringResource(R.string.debit_form_title),
                navigation = {
                    androidx.compose.material3.IconButton(onClick = onBackClick) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            DebitSubmitBar(
                state = uiState,
                onSubmit = viewModel::requestSubmit,
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        DebitFormBody(
            uiState = uiState,
            viewModel = viewModel,
            onOpenPendingDebits = onOpenPendingDebits,
            onLoginClick = { showLoginDialog = true },
            modifier = Modifier.padding(innerPadding),
        )
    }
}

/** What the screen does by itself: asks to log in, tells messages and closes once the report is sent or stored. */
@Composable
private fun DebitFormEffects(
    uiState: DebitFormUiState,
    viewModel: DebitFormViewModel,
    authViewModel: AuthViewModel,
    authState: AuthState,
    snackbarHostState: SnackbarHostState,
    showLoginDialog: Boolean,
    onShowLoginDialogChange: (Boolean) -> Unit,
    onSubmissionSuccess: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(showLoginDialog, authState) {
        if (showLoginDialog && authState is AuthState.Connected) {
            onShowLoginDialogChange(false)
        }
    }

    LaunchedEffect(uiState.loginRequiredMessage) {
        uiState.loginRequiredMessage?.let { message ->
            authViewModel.showMessage(message)
            onShowLoginDialogChange(true)
            viewModel.clearLoginRequiredMessage()
        }
    }

    LaunchedEffect(uiState.transientMessage) {
        if (uiState.lastSubmissionStatus != null) return@LaunchedEffect
        uiState.transientMessage?.let {
            snackbarHostState.showSnackbar(it.asString(context))
            viewModel.clearTransientMessage()
        }
    }

    LaunchedEffect(uiState.lastSubmissionStatus) {
        val status = uiState.lastSubmissionStatus ?: return@LaunchedEffect
        // The form closes right away: a toast keeps the confirmation visible on the next screen.
        uiState.transientMessage?.let { message ->
            Toast.makeText(context, message.asString(context), Toast.LENGTH_LONG).show()
            viewModel.clearTransientMessage()
        }
        viewModel.clearLastSubmissionStatus()
        when (status) {
            DebitSubmissionStatus.SUBMITTED, DebitSubmissionStatus.SUBMITTED_UNCONFIRMED -> onSubmissionSuccess()
            DebitSubmissionStatus.QUEUED_OFFLINE -> onClose()
        }
    }
}

@Composable
private fun DebitFormBody(
    uiState: DebitFormUiState,
    viewModel: DebitFormViewModel,
    onOpenPendingDebits: () -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalDcSpacing.current
    val positions = remember { DebitFormField.entries.associateWith { BringIntoViewRequester() } }
    // Something missing: the form goes to the first of them, which says it is required.
    LaunchedEffect(uiState.refusedCount) {
        if (uiState.refusedCount > 0) uiState.missingFields.firstOrNull()?.let { positions.getValue(it).bringIntoView() }
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DebitFormHeader(uiState = uiState, onOpenPendingDebits = onOpenPendingDebits)

        DatePickerField(
            date = uiState.observationDate,
            maxDate = uiState.canyonToday,
            onDateSelected = viewModel::onObservationDateSelected,
        )

        ObservationTypeSection(
            selected = uiState.observationType,
            error = uiState.errorOf(DebitFormField.TYPE)?.asString(),
            onSelected = viewModel::onObservationTypeChanged,
            modifier = Modifier.bringIntoViewRequester(positions.getValue(DebitFormField.TYPE)),
        )

        DebitLevelSection(
            selected = uiState.debitLevel,
            error = uiState.errorOf(DebitFormField.LEVEL)?.asString(),
            onSelected = viewModel::onDebitLevelChanged,
            modifier = Modifier.bringIntoViewRequester(positions.getValue(DebitFormField.LEVEL)),
        )

        TemperatureScales(
            water = uiState.waterTemperature,
            air = uiState.airTemperature,
            onWaterChanged = viewModel::onWaterTemperatureChanged,
            onAirChanged = viewModel::onAirTemperatureChanged,
        )

        CommentField(uiState.comment, viewModel::onCommentChanged)

        if (uiState.isConnected) {
            OutlinedTextField(
                value = uiState.personalComment,
                onValueChange = viewModel::onPersonalCommentChanged,
                label = { Text(stringResource(R.string.debit_personal_comment)) },
                supportingText = { Text(stringResource(R.string.debit_personal_comment_help)) },
                modifier = Modifier.fillMaxWidth().testTag(TestTags.DEBIT_PERSONAL_COMMENT_FIELD),
            )
        }

        // What was seen comes first; who publishes it last, folded once it is known.
        ObserverIdentitySection(
            state = uiState,
            onLoginClick = onLoginClick,
            onNameChanged = viewModel::onObserverNameChanged,
            onEmailChanged = viewModel::onObserverEmailChanged,
            positions = positions,
        )
    }
}

@Composable
private fun CommentField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.debit_comment_optional)) },
        modifier = Modifier.fillMaxWidth().testTag(TestTags.DEBIT_COMMENT_FIELD),
    )
}

@Composable
private fun DebitFormHeader(uiState: DebitFormUiState, onOpenPendingDebits: () -> Unit) {
    Column {
        uiState.canyonName?.let { name ->
            Text(text = name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = uiState.canyonPlace.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.form_required_legend),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (uiState.pendingCount > 0) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = pluralStringResource(R.plurals.debit_pending_count, uiState.pendingCount, uiState.pendingCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .weight(1f)
                    .testTag(TestTags.DEBIT_PENDING_COUNT),
            )
            TextButton(onClick = onOpenPendingDebits) {
                Text(stringResource(R.string.pending_debits_view))
            }
        }
    }
}

/** The last reading before the report is published: it is public, under the person's name. */
@Composable
private fun DebitConfirmationDialog(state: DebitFormUiState, onConfirm: () -> Unit, onEdit: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val level = state.debitLevel
    AlertDialog(
        onDismissRequest = onEdit,
        title = { Text(stringResource(R.string.debit_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    state.canyonName?.let { Text(it, fontWeight = FontWeight.Bold) }
                    Text(state.observationDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)))
                    when (state.observationType) {
                        ObservationType.PARCOURU -> Text(stringResource(R.string.debit_type_descended))
                        ObservationType.NON_PARCOURU -> Text(stringResource(R.string.debit_type_not_descended))
                        null -> Unit
                    }
                    if (level != null) {
                        Text(
                            text = stringResource(R.string.debit_confirm_level, debitLevelLabel(level)),
                            fontWeight = FontWeight.Bold,
                            color = debitLevelColor(level),
                        )
                    }
                    // Set by a slide of the finger: read again like the rest.
                    waterTemperatureLabel(state.waterTemperature)?.let {
                        Text(stringResource(R.string.debit_confirm_temperature, stringResource(R.string.debit_temperature_water_label), it))
                    }
                    airTemperatureLabel(state.airTemperature)?.let {
                        Text(stringResource(R.string.debit_confirm_temperature, stringResource(R.string.debit_temperature_air_label), it))
                    }
                    state.comment.trim().takeIf { it.isNotEmpty() }?.let {
                        Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    text = stringResource(R.string.debit_confirm_public, state.observerName.trim()),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!state.isOnline) {
                    Text(
                        text = stringResource(R.string.debit_confirm_offline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(TestTags.DEBIT_CONFIRM_BUTTON)) {
                Text(stringResource(R.string.debit_confirm_publish))
            }
        },
        dismissButton = { TextButton(onClick = onEdit) { Text(stringResource(R.string.debit_confirm_edit)) } },
    )
}

@Composable
private fun DebitSubmitBar(state: DebitFormUiState, onSubmit: () -> Unit) {
    val isSubmitting = state.isSubmitting
    val colors = LocalDcColors.current
    Surface(
        color = colors.surfaceOverlay,
        tonalElevation = 0.dp,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Always in sight: what is missing, else the name the report will carry.
            val error = state.error?.asString()
            val identity = state.observerName.trim().takeIf { it.isNotEmpty() }?.let { stringResource(R.string.debit_published_as, it) }
            (error ?: identity)?.let {
                Text(
                    text = it,
                    color = if (error != null) MaterialTheme.colorScheme.error else colors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (error != null) FontWeight.SemiBold else null,
                    modifier = Modifier.semantics { if (error != null) liveRegion = LiveRegionMode.Polite },
                )
            }
            Button(
                onClick = onSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.DEBIT_SUBMIT_BUTTON),
                shape = LocalDcShapes.current.xl,
                enabled = !isSubmitting,
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.height(18.dp))
                } else {
                    Text(stringResource(R.string.debit_submit))
                }
            }
        }
    }
}

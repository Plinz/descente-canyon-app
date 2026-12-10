package fr.descentecanyon.app.ui.proposal

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.SheetPoint
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.design.DcEmptyState
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding

/** The point being placed: its index in the sheet (null for a new one) and where the picker starts. */
private data class PointEdit(val index: Int?, val point: SheetPoint)

/**
 * A new canyon, or a change to a canyon added in the app, written as a sheet of the site and sent
 * for review: nothing is published before the operator of the app's server approves it.
 */
@Composable
fun CanyonProposalScreen(
    onClose: () -> Unit,
    onOpenCanyon: (Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CanyonProposalViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val contentWidth = rememberDcContentWidth(maxWidth = 720.dp)
    val horizontalPadding = rememberDcScreenHorizontalPadding()
    var editing by remember { mutableStateOf<PointEdit?>(null) }
    var confirmClose by rememberSaveable { mutableStateOf(false) }

    val message = state.message?.asString()
    LaunchedEffect(message) {
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.messageShown()
        }
    }
    val hasContent = state.draft != (state.original ?: SheetDraft())
    val close = { if (hasContent && state.sent == null) confirmClose = true else onClose() }

    if (confirmClose) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text(stringResource(R.string.proposal_discard_title)) },
            text = { Text(stringResource(R.string.proposal_discard_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClose = false
                    onClose()
                }) { Text(stringResource(R.string.proposal_discard_action), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    editing?.let { edit ->
        val others = state.draft.points.filterIndexed { index, _ -> index != edit.index }
        SheetPointPicker(
            initial = edit.point,
            isNew = edit.index == null && state.draft.points.isEmpty(),
            otherMarkers = others.mapIndexed { index, point -> point.toMarker(-1 - index) } + state.nearby.map { it.summary },
            onSave = { point ->
                viewModel.savePoint(edit.index, point)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            CompactAppBar(
                title = stringResource(if (state.isEdit) R.string.proposal_title_edit else R.string.proposal_title_new),
                navigation = {
                    IconButton(onClick = close) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close)) }
                },
                actions = {
                    if (state.sent == null && state.isAvailable && !state.isLoading && state.loadError == null) {
                        TextButton(onClick = viewModel::send, enabled = !state.isSending) { Text(stringResource(R.string.proposal_send)) }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = LocalDcColors.current.backgroundBase,
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding).imePadding(), contentAlignment = Alignment.TopCenter) {
            when {
                !state.isAvailable -> DcEmptyState(title = stringResource(R.string.proposal_unavailable))

                state.isLoading -> CircularProgressIndicator(modifier = Modifier.padding(32.dp))

                state.loadError != null -> DcEmptyState(title = state.loadError!!.asString())

                state.sent != null -> SentContent(isEdit = state.isEdit, onClose = onClose)

                else -> ProposalForm(
                    state = state,
                    viewModel = viewModel,
                    onAddPoint = { type -> editing = PointEdit(null, newPoint(type, state.draft)) },
                    onEditPoint = { index -> editing = PointEdit(index, state.draft.points[index]) },
                    onOpenCanyon = onOpenCanyon,
                    modifier = Modifier.width(contentWidth),
                    horizontalPadding = horizontalPadding,
                )
            }
        }
    }
}

/** A new point starts at the point that places the canyon, else at the middle of the Alps. */
private fun newPoint(type: GeoPointType, draft: SheetDraft): SheetPoint {
    val anchor = draft.anchor
    return SheetPoint(type, anchor?.latitude ?: DEFAULT_LATITUDE, anchor?.longitude ?: DEFAULT_LONGITUDE)
}

private fun SheetPoint.toMarker(id: Int) = CanyonSummary(
    id = id,
    nom = title,
    pays = "",
    cotation = "",
    url = "",
    latitude = latitude,
    longitude = longitude,
    markerType = type,
)

private const val DEFAULT_LATITUDE = 45.0
private const val DEFAULT_LONGITUDE = 6.0

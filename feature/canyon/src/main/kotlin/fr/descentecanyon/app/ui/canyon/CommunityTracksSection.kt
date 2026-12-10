package fr.descentecanyon.app.ui.canyon

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CommunityTrack
import fr.descentecanyon.app.domain.model.CommunityTracks
import fr.descentecanyon.app.domain.model.TrackRole
import fr.descentecanyon.app.domain.model.TrackVote
import fr.descentecanyon.app.domain.model.toGpx
import fr.descentecanyon.app.ui.common.LocalAppLinks
import fr.descentecanyon.app.ui.common.UiText
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.common.expandToggle
import fr.descentecanyon.app.ui.common.shareText
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.LocalDcColors
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_GPX_BYTES = 2 * 1024 * 1024
private val GPX_MIME_TYPES = arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream", "*/*")
private const val MESSAGE_DURATION_MS = 6_000L

/** Every track in display order (kept ones, then those set aside): its index gives its colour on the page and on the map. */
internal val CommunityTracks.ordered: List<CommunityTrack> get() = visible + discredited

/**
 * GPS tracks shared by the people using the app, ranked by their votes: a section of the Topo tab
 * shaped like the others (folded, with a summary). Shown only when the app's server is on; nothing
 * to moderate: no name, no comment, the votes set bad tracks aside.
 */
@Composable
internal fun CommunityTracksSection(
    canyonName: String,
    onShowMap: (() -> Unit)?,
    modifier: Modifier = Modifier,
    viewModel: CommunityTracksViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.isAvailable) return

    val context = LocalContext.current
    val colors = LocalDcColors.current
    val scope = rememberCoroutineScope()
    var expanded by rememberSaveable { mutableStateOf(false) }
    // The file read is kept out of the saved state: too big for it, so a rotation drops the dialog.
    var pendingUpload by remember { mutableStateOf<ByteArray?>(null) }
    // Tracks are kept by id, which survives a rotation (the file picker is a screen of its own).
    var exportTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteCandidateId by rememberSaveable { mutableStateOf<String?>(null) }
    var showDiscredited by rememberSaveable { mutableStateOf(false) }
    val roleLabels = TrackRole.entries.associateWith { trackRoleLabel(it) }
    val tracks = state.tracks
    val ordered = tracks?.ordered.orEmpty()

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { readUpTo(context, uri, MAX_GPX_BYTES + 1) }
            when {
                bytes == null -> viewModel.showMessage(UiText.res(R.string.track_file_unreadable))
                bytes.size > MAX_GPX_BYTES -> viewModel.showMessage(UiText.res(R.string.track_error_too_large))
                else -> pendingUpload = bytes
            }
        }
    }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val track = ordered.firstOrNull { it.id == exportTrackId }
        exportTrackId = null
        if (uri == null || track == null) return@rememberLauncherForActivityResult
        val gpx = track.toGpx("$canyonName – ${roleLabels.getValue(track.role)}")
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(gpx.toByteArray()) } != null
                }.getOrDefault(false)
            }
            viewModel.showMessage(UiText.res(if (written) R.string.track_exported else R.string.error_storage))
        }
    }

    DcCard(
        modifier = modifier.fillMaxWidth(),
        variant = if (expanded) DcCardVariant.Elevated else DcCardVariant.Surface,
        contentPadding = 0.dp,
    ) {
        Column {
            TracksHeader(
                state = state,
                roleLabels = roleLabels,
                expanded = expanded,
                onToggle = { expanded = !expanded },
            )
            AnimatedVisibility(visible = expanded) {
                Column {
                    HorizontalDivider(color = colors.borderSubtle)
                    TracksBody(
                        state = state,
                        roleLabels = roleLabels,
                        canyonName = canyonName,
                        showDiscredited = showDiscredited,
                        onToggleDiscredited = { showDiscredited = !showDiscredited },
                        onShowMap = onShowMap,
                        onVote = viewModel::vote,
                        onExport = { track ->
                            exportTrackId = track.id
                            createFile.launch(exportFileName(canyonName, roleLabels.getValue(track.role)))
                        },
                        onDelete = { deleteCandidateId = it.id },
                        onPickFile = { pickFile.launch(GPX_MIME_TYPES) },
                        onMessageShown = viewModel::consumeMessage,
                    )
                }
            }
        }
    }

    pendingUpload?.let { bytes ->
        UploadTrackDialog(
            roleLabels = roleLabels,
            onDismiss = { pendingUpload = null },
            onConfirm = { role ->
                pendingUpload = null
                viewModel.upload(role, bytes)
            },
        )
    }
    ordered.firstOrNull { it.id == deleteCandidateId }?.let { track ->
        AlertDialog(
            onDismissRequest = { deleteCandidateId = null },
            title = { Text(stringResource(R.string.track_delete_title)) },
            text = { Text(stringResource(R.string.track_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteCandidateId = null
                    viewModel.delete(track)
                }) { Text(stringResource(R.string.track_delete_confirm)) }
            },
            dismissButton = { TextButton(onClick = { deleteCandidateId = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The title of the section and, folded, its summary: how many tracks and the first two. */
@Composable
private fun TracksHeader(state: CommunityTracksUiState, roleLabels: Map<TrackRole, String>, expanded: Boolean, onToggle: () -> Unit) {
    val tracks = state.tracks
    val firstTracks = mutableListOf<String>()
    tracks?.visible?.take(2)?.forEach { firstTracks += "${roleLabels.getValue(it.role)} ${trackLength(it)}" }
    val preview = when {
        tracks == null && state.isLoading -> stringResource(R.string.tracks_loading)
        tracks == null -> stringResource(R.string.tracks_unavailable)
        tracks.visible.isEmpty() -> stringResource(R.string.tracks_empty)
        else -> firstTracks.joinToString(" · ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .expandToggle(expanded) { onToggle() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.tracks_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (!expanded) {
                Text(
                    text = if (tracks == null || tracks.ordered.isEmpty()) {
                        preview
                    } else {
                        pluralStringResource(R.plurals.tracks_count, tracks.visible.size, tracks.visible.size) + " · " + preview
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDcColors.current.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** What the unfolded section holds: the tracks, the set-aside ones on demand, the messages and the buttons. */
@Composable
private fun TracksBody(
    state: CommunityTracksUiState,
    roleLabels: Map<TrackRole, String>,
    canyonName: String,
    showDiscredited: Boolean,
    onToggleDiscredited: () -> Unit,
    onShowMap: (() -> Unit)?,
    onVote: (CommunityTrack, TrackVote) -> Unit,
    onExport: (CommunityTrack) -> Unit,
    onDelete: (CommunityTrack) -> Unit,
    onPickFile: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val context = LocalContext.current
    val appLinks = LocalAppLinks.current
    val colors = LocalDcColors.current
    val tracks = state.tracks
    val ordered = tracks?.ordered.orEmpty()
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.tracks_intro),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        when {
            tracks == null && state.isLoading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            tracks == null -> Text(stringResource(R.string.tracks_unavailable), style = MaterialTheme.typography.bodyMedium)

            tracks.tracks.isEmpty() -> Text(
                stringResource(R.string.tracks_empty),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        tracks?.visible?.forEach { track ->
            TrackRow(
                track = track,
                colorIndex = ordered.indexOf(track),
                roleLabel = roleLabels.getValue(track.role),
                enabled = state.isOnline && track.id !in state.busyTrackIds,
                onVote = { vote -> onVote(track, vote) },
                onExport = { onExport(track) },
                onShare = appLinks.canyonTrack(track.canyonId, canyonName, track.id)?.let { link ->
                    { context.shareText("${roleLabels.getValue(track.role)} — $canyonName\n$link") }
                },
                onDelete = { onDelete(track) },
            )
        }
        val discredited = tracks?.discredited.orEmpty()
        if (discredited.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pluralStringResource(R.plurals.tracks_discredited, discredited.size, discredited.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onToggleDiscredited) {
                    Text(
                        stringResource(
                            if (showDiscredited) R.string.tracks_hide_discredited else R.string.tracks_show_discredited,
                        ),
                    )
                }
            }
            if (showDiscredited) {
                discredited.forEach { track ->
                    TrackRow(
                        track = track,
                        colorIndex = ordered.indexOf(track),
                        roleLabel = roleLabels.getValue(track.role),
                        enabled = state.isOnline && track.id !in state.busyTrackIds,
                        onVote = { vote -> onVote(track, vote) },
                        onExport = null,
                        onDelete = { onDelete(track) },
                    )
                }
            }
        }
        if (tracks != null && !state.isOnline) {
            ReadAtLine(tracks)
        }
        state.message?.let { message ->
            Text(message.asString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            LaunchedEffect(message) {
                delay(MESSAGE_DURATION_MS)
                onMessageShown()
            }
        }
        if (state.isUploading) {
            Text(
                stringResource(R.string.track_uploading),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        TracksActions(state, onShowMap, onPickFile)
    }
}

/** Offline, the tracks are those of the last visit: this says from when. */
@Composable
private fun ReadAtLine(tracks: CommunityTracks) {
    val locale = LocalConfiguration.current.locales[0]
    val readAt = remember(tracks.fetchedAt, locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(locale)
            .format(tracks.fetchedAt.atZone(ZoneId.systemDefault()))
    }
    Text(
        stringResource(R.string.tracks_read_at, readAt),
        style = MaterialTheme.typography.bodySmall,
        color = LocalDcColors.current.textSecondary,
    )
}

@Composable
private fun TracksActions(state: CommunityTracksUiState, onShowMap: (() -> Unit)?, onPickFile: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onShowMap != null && state.tracks?.visible?.isNotEmpty() == true) {
            TextButton(onClick = onShowMap) {
                Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.show_map_points), modifier = Modifier.padding(start = 6.dp))
            }
        }
        TextButton(onClick = onPickFile, enabled = state.isOnline && !state.isUploading) {
            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.tracks_add), modifier = Modifier.padding(start = 6.dp))
        }
    }
    if (!state.isOnline) {
        Text(
            stringResource(R.string.tracks_need_network),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
        )
    }
}

@Composable
private fun UploadTrackDialog(roleLabels: Map<TrackRole, String>, onDismiss: () -> Unit, onConfirm: (TrackRole) -> Unit) {
    var role by rememberSaveable { mutableStateOf(TrackRole.APPROACH) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.track_upload_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.track_upload_role), style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup()) {
                    TrackRole.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = role == option, role = Role.RadioButton, onClick = { role = option })
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = role == option, onClick = null)
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                Text(roleLabels.getValue(option), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    trackRoleHint(option),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalDcColors.current.textSecondary,
                                )
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.track_upload_terms),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDcColors.current.textSecondary,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(role) }) { Text(stringResource(R.string.track_upload_send)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun exportFileName(canyonName: String, roleLabel: String): String =
    "${canyonName}_$roleLabel.gpx".replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")

private fun readUpTo(context: Context, uri: Uri, limit: Int): ByteArray? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (output.size() < limit) {
            val read = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        output.toByteArray()
    }
}.getOrNull()

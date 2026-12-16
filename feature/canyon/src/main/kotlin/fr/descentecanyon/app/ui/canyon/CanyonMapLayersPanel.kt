package fr.descentecanyon.app.ui.canyon

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CommunityTrack
import fr.descentecanyon.app.domain.model.OfflineMapArea
import fr.descentecanyon.app.domain.model.TrackStanding
import fr.descentecanyon.app.ui.map.trackColor
import kotlin.math.roundToInt

/** The offline map of the canyon (only with the server's tiles), as the Layers panel shows it. */
internal data class OfflineMapUi(val area: OfflineMapArea?, val onDownload: () -> Unit, val onDelete: () -> Unit)

/** Download, progress, or what is on the phone and how to remove it. */
@Composable
private fun OfflineMapRow(offline: OfflineMapUi) {
    val context = LocalContext.current
    val area = offline.area
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                if (area?.complete == true) Icons.Default.OfflinePin else Icons.Default.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.map_offline_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val status = when {
                    area == null -> stringResource(R.string.map_offline_hint)
                    area.complete -> stringResource(R.string.map_offline_ready, Formatter.formatShortFileSize(context, area.sizeBytes))
                    area.failed -> stringResource(R.string.map_offline_failed)
                    else -> stringResource(R.string.map_offline_progress, (area.progress * 100).roundToInt())
                }
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (area?.forOuting == true) {
                    Text(
                        stringResource(R.string.map_offline_for_outing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (area != null && !area.complete && !area.failed) {
            LinearProgressIndicator(progress = { area.progress }, modifier = Modifier.fillMaxWidth())
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (area == null) {
                TextButton(onClick = offline.onDownload) { Text(stringResource(R.string.map_offline_download)) }
            } else {
                TextButton(onClick = offline.onDelete) { Text(stringResource(R.string.map_offline_delete)) }
            }
        }
    }
}

/**
 * What the map draws besides the points, and whether the panel that picks it is open: all the tracks
 * by default, each can be hidden, set-aside ones on demand, and the watershed.
 */
internal class MapLayersState(
    showWatershed: MutableState<Boolean>,
    open: MutableState<Boolean>,
    hiddenTrackIds: MutableState<List<String>>,
    showDiscreditedTracks: MutableState<Boolean>,
) {
    var showWatershed by showWatershed
    var open by open
    var hiddenTrackIds by hiddenTrackIds
    var showDiscreditedTracks by showDiscreditedTracks

    fun toggleTrack(id: String) {
        hiddenTrackIds = if (id in hiddenTrackIds) hiddenTrackIds - id else hiddenTrackIds + id
    }

    /** Shows a track whatever hid it. */
    fun reveal(track: CommunityTrack) {
        hiddenTrackIds = hiddenTrackIds - track.id
        if (track.standing == TrackStanding.DISCREDITED) showDiscreditedTracks = true
    }
}

@Composable
internal fun rememberMapLayersState(canyonId: Int): MapLayersState {
    val showWatershed = rememberSaveable(canyonId) { mutableStateOf(false) }
    val open = rememberSaveable(canyonId) { mutableStateOf(false) }
    val hiddenTrackIds = rememberSaveable(canyonId) { mutableStateOf(listOf<String>()) }
    val showDiscreditedTracks = rememberSaveable(canyonId) { mutableStateOf(false) }
    return remember(showWatershed, open, hiddenTrackIds, showDiscreditedTracks) {
        MapLayersState(showWatershed, open, hiddenTrackIds, showDiscreditedTracks)
    }
}

/** What the map draws besides the points: the watershed and the shared tracks, each with its colour. */
@Composable
internal fun MapLayersPanel(
    hasWatershed: Boolean,
    watershedAreaKm2: Double?,
    tracks: List<CommunityTrack>,
    state: MapLayersState,
    offlineMap: OfflineMapUi?,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.widthIn(max = 340.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 5.dp),
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            Row(modifier = Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.map_layers),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { state.open = false }) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.map_layers_close))
                }
            }
            offlineMap?.let { offline ->
                OfflineMapRow(offline)
                if (hasWatershed || tracks.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            }
            if (hasWatershed) {
                WatershedRow(state.showWatershed, watershedAreaKm2, onShowChange = { state.showWatershed = it })
            }
            if (tracks.isNotEmpty()) {
                if (hasWatershed) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                TracksLayers(
                    tracks = tracks,
                    hiddenTrackIds = state.hiddenTrackIds,
                    showDiscredited = state.showDiscreditedTracks,
                    onToggleTrack = state::toggleTrack,
                    onShowDiscreditedChange = { state.showDiscreditedTracks = it },
                )
            }
        }
    }
}

@Composable
private fun WatershedRow(show: Boolean, areaKm2: Double?, onShowChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = show, role = Role.Switch, onValueChange = onShowChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Default.WaterDrop, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.map_watershed),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            areaKm2?.let { area ->
                Text(
                    stringResource(R.string.map_watershed_area, formatAreaKm2(area)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = show, onCheckedChange = null)
    }
}

/** The shared tracks, one line each with its colour on the map, and the switch for the set-aside ones. */
@Composable
private fun TracksLayers(
    tracks: List<CommunityTrack>,
    hiddenTrackIds: List<String>,
    showDiscredited: Boolean,
    onToggleTrack: (String) -> Unit,
    onShowDiscreditedChange: (Boolean) -> Unit,
) {
    Text(
        stringResource(R.string.tracks_title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
    tracks.forEachIndexed { index, track ->
        val discredited = track.standing == TrackStanding.DISCREDITED
        if (discredited && !showDiscredited) return@forEachIndexed
        TrackLayerRow(
            track = track,
            colorIndex = index,
            shown = track.id !in hiddenTrackIds,
            onToggle = { onToggleTrack(track.id) },
        )
    }
    if (tracks.any { it.standing == TrackStanding.DISCREDITED }) {
        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = showDiscredited, role = Role.Switch, onValueChange = onShowDiscreditedChange)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.map_tracks_show_discredited),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = showDiscredited, onCheckedChange = null)
        }
    }
}

@Composable
private fun TrackLayerRow(track: CommunityTrack, colorIndex: Int, shown: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = shown, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(width = 22.dp, height = 5.dp)
                .background(Color(trackColor(colorIndex)), RoundedCornerShape(3.dp)),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    trackRoleLabel(track.role),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    trackStandingLabel(track),
                    style = MaterialTheme.typography.labelSmall,
                    color = trackStandingColor(track.standing),
                )
            }
            Text(
                trackFacts(track),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(checked = shown, onCheckedChange = null)
    }
}

package fr.descentecanyon.app.ui.canyon

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.ui.map.MapCameraState
import fr.descentecanyon.app.ui.map.MapScaleBar
import fr.descentecanyon.app.ui.map.PointMarker
import fr.descentecanyon.app.ui.map.pointComposeColor
import fr.descentecanyon.app.ui.test.TestTags
import java.util.Locale
import kotlin.math.roundToInt

/** Over the bottom of the map: the scale, the card of the point picked, and the strip of the points. */
@Composable
internal fun MapPointsPanel(
    camera: MapCameraState?,
    points: List<GeoPoint>,
    distances: List<Double?>,
    selectedPointId: Int?,
    onNavigate: (GeoPoint) -> Unit,
    onCopyCoordinates: (GeoPoint) -> Unit,
    /** How to send the link of a point, by its name; null without links. */
    shareAction: (GeoPoint, String) -> (() -> Unit)?,
    onClose: () -> Unit,
    onPointClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        camera?.let { MapScaleBar(latitude = it.latitude, zoom = it.zoom) }
        points.getOrNull((selectedPointId ?: 0) - 1)?.let { point ->
            PointCard(
                point = point,
                distanceMeters = distances.getOrNull(points.indexOf(point)),
                onNavigate = { onNavigate(point) },
                onCopyCoordinates = { onCopyCoordinates(point) },
                onClose = onClose,
                onShare = shareAction(point, point.displayName()),
            )
        }
        if (points.isNotEmpty()) {
            PointsStrip(
                points = points,
                selectedId = selectedPointId,
                distances = distances,
                onPointClick = onPointClick,
            )
        }
    }
}

/** The points as chips with the map's markers: the legend of the map, and a tap goes to a point. */
@Composable
private fun PointsStrip(
    points: List<GeoPoint>,
    selectedId: Int?,
    distances: List<Double?>,
    onPointClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().testTag(TestTags.MAP_POINTS_STRIP),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 3.dp,
        shape = RoundedCornerShape(20.dp),
    ) {
        val listState = rememberLazyListState()
        // A point picked on the map brings its chip into view.
        LaunchedEffect(selectedId) {
            val index = (selectedId ?: return@LaunchedEffect) - 1
            val visible = listState.layoutInfo.visibleItemsInfo.any {
                it.index == index && it.offset >= 0 &&
                    it.offset + it.size <= listState.layoutInfo.viewportEndOffset
            }
            if (!visible) listState.animateScrollToItem(index)
        }
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The rank is the identity of a point on the map; the id keeps the chip with its point.
            itemsIndexed(points, key = { index, point -> "$index-${point.id}" }) { index, point ->
                PointChip(
                    point = point,
                    selected = selectedId == index + 1,
                    distanceMeters = distances.getOrNull(index),
                    onClick = { onPointClick(index + 1) },
                )
            }
        }
    }
}

@Composable
private fun PointChip(point: GeoPoint, selected: Boolean, distanceMeters: Double?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { this.selected = selected },
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (selected) BorderStroke(2.dp, point.type.pointComposeColor()) else null,
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PointMarker(type = point.type, size = 28.dp)
            Column {
                Text(
                    text = point.displayName(),
                    modifier = Modifier.widthIn(max = 180.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                distanceMeters?.let { meters ->
                    Text(text = distanceText(meters), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** The point picked on the map or in the strip: what it is, where, how far, and the ways to get there. */
@Composable
private fun PointCard(
    point: GeoPoint,
    distanceMeters: Double?,
    onNavigate: () -> Unit,
    onCopyCoordinates: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Sends the link of this point: the map of the canyon on it, in the app or in a browser. */
    onShare: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth().testTag(TestTags.MAP_POINT_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 5.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            PointMarker(type = point.type, size = 36.dp, modifier = Modifier.padding(top = 2.dp))
            PointDetails(point, distanceMeters, Modifier.weight(1f).padding(start = 12.dp, top = 2.dp))
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
            }
        }
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = onNavigate) {
                Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.navigate))
            }
            OutlinedButton(onClick = onCopyCoordinates) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.map_point_copy))
            }
            if (onShare != null) {
                IconButton(onClick = onShare, modifier = Modifier.testTag(TestTags.MAP_POINT_SHARE)) {
                    Icon(Icons.Default.Share, contentDescription = stringResource(R.string.map_point_share))
                }
            }
        }
    }
}

@Composable
private fun PointDetails(point: GeoPoint, distanceMeters: Double?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val name = point.displayName()
        Text(text = name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        point.type.label().takeIf { it != name }?.let { kind ->
            Text(text = kind, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        point.sourceNote()?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        point.displaySubtitle()?.let { remark ->
            Text(text = remark, style = MaterialTheme.typography.bodyMedium)
        }
        distanceMeters?.let { meters ->
            Text(
                text = stringResource(R.string.map_point_distance, distanceText(meters)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = stringResource(R.string.map_location_coordinates, point.latitude, point.longitude),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "850 m", "1,2 km", "14 km": rounded as a walker reads it. */
@Composable
internal fun distanceText(meters: Double): String {
    val locale = LocalConfiguration.current.locales[0]
    return when {
        meters < 1_000 -> stringResource(R.string.track_length_m, (meters / 10).roundToInt() * 10)
        meters < 10_000 -> stringResource(R.string.track_length_km, String.format(locale, "%.1f", meters / 1_000))
        else -> stringResource(R.string.track_length_km, String.format(locale, "%.0f", meters / 1_000))
    }
}

/** Decimal degrees with a dot, the format GPS devices and map apps accept. */
internal fun GeoPoint.coordinatesText(): String = String.format(Locale.ROOT, "%.6f, %.6f", latitude, longitude)

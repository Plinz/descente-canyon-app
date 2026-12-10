package fr.descentecanyon.app.ui.outing

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CompassDirection
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointSource
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Instant
import kotlin.math.roundToInt

/** The position to read to the rescuers or to send, with the closest point of the canyon. */
@Composable
internal fun PositionCard(
    state: EmergencyUiState,
    hasPermission: Boolean,
    hasPrecisePermission: Boolean,
    isUnavailable: Boolean,
    onRequestPermission: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    DcCard(modifier = Modifier.fillMaxWidth().testTag(TestTags.EMERGENCY_POSITION)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.MyLocation, contentDescription = null)
                Text(
                    stringResource(R.string.emergency_position_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            val fix = state.position
            if (hasPermission && !hasPrecisePermission) {
                // Rescuers need the exact place, not a circle of a few kilometres.
                Text(
                    stringResource(R.string.emergency_position_approximate),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.emergency_position_precise_permission))
                }
            }
            when {
                fix != null -> {
                    val decimal = coordinatesText(fix.latitude, fix.longitude)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(decimal, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(toDegreesMinutes(fix.latitude, fix.longitude), style = MaterialTheme.typography.bodyLarge)
                        }
                        IconButton(onClick = { copyToClipboard(context, decimal) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.copy_coordinates))
                        }
                    }
                    val details = listOfNotNull(
                        fix.accuracyMeters?.roundToInt()?.let { stringResource(R.string.emergency_position_accuracy, it) },
                        fix.altitudeMeters?.roundToInt()?.let { stringResource(R.string.emergency_position_altitude, it) },
                        stringResource(R.string.emergency_position_time, formatClock(Instant.ofEpochMilli(fix.timeEpochMs), locale)),
                    ).joinToString(" · ")
                    Text(details, style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary)
                    state.nearestPoint?.let { nearest ->
                        Text(
                            stringResource(
                                R.string.emergency_nearest_point,
                                pointLabel(nearest.point),
                                formatDistance(nearest.distanceMeters ?: 0, locale),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    val message = emergencyMessage(resources, state, fix, locale)
                    // Stacked: the labels must stay whole on narrow phones.
                    Button(onClick = { sendSms(context, message) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Filled.Message, contentDescription = null)
                        Text(stringResource(R.string.emergency_send_sms), modifier = Modifier.padding(start = 8.dp))
                    }
                    OutlinedButton(onClick = { share(context, message) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Text(stringResource(R.string.emergency_share), modifier = Modifier.padding(start = 8.dp))
                    }
                }

                !hasPermission -> OutlinedButton(onClick = onRequestPermission) {
                    Text(stringResource(R.string.emergency_position_permission))
                }

                isUnavailable -> Text(stringResource(R.string.emergency_position_unavailable), style = MaterialTheme.typography.bodyMedium)

                else -> Text(stringResource(R.string.emergency_position_waiting), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun PointRow(item: EmergencyPoint) {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val point = item.point
    val coordinates = coordinatesText(point.latitude, point.longitude)
    val label = pointLabel(point)
    // Escape routes stand out: getting out of the canyon is often the first thing to do.
    val variant = if (point.type == GeoPointType.ECHAPPATOIRE) DcCardVariant.Condition else DcCardVariant.Surface
    DcCard(modifier = Modifier.fillMaxWidth(), variant = variant, contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                item.distanceMeters?.let { distance ->
                    Text(
                        listOfNotNull(formatDistance(distance, locale), item.direction?.let { directionLabel(it) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                pointSourceNote(point.source)?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
                pointNotes(point, label).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Text(coordinates, style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary)
            }
            IconButton(onClick = { navigateTo(context, point, label) }) {
                Icon(Icons.Default.Directions, contentDescription = stringResource(R.string.emergency_navigate_to, label))
            }
            IconButton(onClick = { copyToClipboard(context, coordinates) }) {
                Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.copy_coordinates))
            }
        }
    }
}

/** The "engagement" section of the sheet: how committing the canyon is and where to get out. */
@Composable
internal fun EngagementCard(engagement: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    DcCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.emergency_engagement_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                engagement,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else ENGAGEMENT_COLLAPSED_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            if (engagement.length > ENGAGEMENT_COLLAPSE_THRESHOLD) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.emergency_read_less else R.string.emergency_read_more))
                }
            }
        }
    }
}

/** The kind of point, which tells the rescuers where it is: its title on the sheet is often a remark. */
@Composable
private fun pointLabel(point: GeoPoint): String = stringResource(pointTypeLabel(point.type))

/** Title and remark of the sheet, besides the kind of point already given. */
private fun pointNotes(point: GeoPoint, label: String): List<String> = listOfNotNull(point.title, point.remark)
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.equals(label, ignoreCase = true) }
    .distinct()

/** A point that is not on the canyon sheet of the site may be off: the rescuers are told. */
@StringRes
private fun pointSourceNote(source: GeoPointSource): Int? = when (source) {
    GeoPointSource.SITE -> null
    GeoPointSource.TOPO -> R.string.geo_point_source_topo
    GeoPointSource.OPENCANYON -> R.string.geo_point_source_opencanyon
    GeoPointSource.ESTIMATED -> R.string.geo_point_source_estimated
}

@StringRes
internal fun pointTypeLabel(type: GeoPointType): Int = when (type) {
    GeoPointType.PARKING_AMONT -> R.string.geo_point_parking_upstream
    GeoPointType.PARKING_AVAL -> R.string.geo_point_parking_downstream
    GeoPointType.ENTREE -> R.string.geo_point_entry
    GeoPointType.SORTIE -> R.string.geo_point_exit
    GeoPointType.POINT_REMARQUABLE -> R.string.geo_point_remarkable
    GeoPointType.ECHAPPATOIRE -> R.string.geo_point_escape
    GeoPointType.UNKNOWN -> R.string.geo_point_gps
}

@Composable
private fun directionLabel(direction: CompassDirection): String = stringResource(
    when (direction) {
        CompassDirection.N -> R.string.direction_north
        CompassDirection.NE -> R.string.direction_north_east
        CompassDirection.E -> R.string.direction_east
        CompassDirection.SE -> R.string.direction_south_east
        CompassDirection.S -> R.string.direction_south
        CompassDirection.SW -> R.string.direction_south_west
        CompassDirection.W -> R.string.direction_west
        CompassDirection.NW -> R.string.direction_north_west
    },
)

private const val ENGAGEMENT_COLLAPSED_LINES = 5
private const val ENGAGEMENT_COLLAPSE_THRESHOLD = 260

package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.ui.design.excludeFromBackGesture
import fr.descentecanyon.app.ui.map.UserTrackingMode
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags

/** Back, the name of the canyon, and the way to the emergency screen, over the top of the map. */
@Composable
internal fun MapTopBar(title: String, onBackClick: () -> Unit, onOpenEmergency: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MapControlButton(
            onClick = onBackClick,
            contentDescription = stringResource(R.string.back),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Surface(
                modifier = Modifier.heightIn(min = 48.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 3.dp,
                shape = RoundedCornerShape(24.dp),
            ) {
                // Centred in the 48 dp of the round buttons: a single line drops its line spacing, so a fixed top padding left it high.
                Text(
                    text = title,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .wrapContentHeight(Alignment.CenterVertically),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        MapControlButton(
            onClick = onOpenEmergency,
            contentDescription = stringResource(R.string.emergency_open),
            modifier = Modifier.testTag(TestTags.EMERGENCY_BUTTON),
        ) {
            Icon(Icons.Default.Sos, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        }
    }
}

/** The layers panel (when there is something to put in it), recentre on the canyon, and the user's location. */
@Composable
internal fun MapSideButtons(
    hasLayers: Boolean,
    layersOpen: Boolean,
    onToggleLayers: () -> Unit,
    onRecenter: () -> Unit,
    location: MapLocation,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (hasLayers) {
            DcHint(
                hint = Hint.CANYON_MAP_LAYERS,
                title = stringResource(R.string.map_layers),
                text = stringResource(R.string.hint_canyon_map_layers_body),
            ) {
                MapControlButton(
                    onClick = onToggleLayers,
                    contentDescription = stringResource(R.string.map_layers),
                    selected = layersOpen,
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null)
                }
            }
        }
        MapControlButton(
            onClick = onRecenter,
            contentDescription = stringResource(R.string.map_recenter_canyon),
        ) {
            Icon(Icons.Default.CenterFocusStrong, contentDescription = null)
        }
        val following = location.trackingMode != UserTrackingMode.NONE
        MapControlButton(
            onClick = location.cycle,
            contentDescription = stringResource(R.string.map_my_location),
            selected = following,
        ) {
            Icon(
                imageVector = if (following) Icons.Default.Navigation else Icons.Default.MyLocation,
                contentDescription = null,
                modifier = if (following) Modifier.rotate((location.heading.degrees ?: 0.0).toFloat()) else Modifier,
            )
        }
    }
}

@Composable
private fun MapControlButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    contentDescription: String,
    selected: Boolean = false,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.excludeFromBackGesture(),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        shadowElevation = 3.dp,
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .semantics { this.contentDescription = contentDescription },
        ) {
            content()
        }
    }
}

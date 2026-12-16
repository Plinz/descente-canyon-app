package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CommunityTrack
import fr.descentecanyon.app.domain.model.TrackVote
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.map.trackColor

/** The colour of the track on the map: a dot in front of its name. */
@Composable
internal fun TrackColorDot(colorIndex: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(12.dp).background(Color(trackColor(colorIndex)), CircleShape))
}

@Composable
internal fun TrackRow(
    track: CommunityTrack,
    colorIndex: Int,
    roleLabel: String,
    enabled: Boolean,
    onVote: (TrackVote) -> Unit,
    onExport: (() -> Unit)?,
    onDelete: () -> Unit,
    /** Sends the link that opens the map of the canyon on this track (in the app, or its page with the GPX file). */
    onShare: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val colors = LocalDcColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TrackColorDot(colorIndex)
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(roleLabel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(trackStandingLabel(track), style = MaterialTheme.typography.labelMedium, color = trackStandingColor(track.standing))
            }
            Text(trackFacts(track), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            if (track.isMine) {
                Text(stringResource(R.string.track_mine), style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VoteToggle(track = track, vote = TrackVote.UP, enabled = enabled, onVote = onVote)
                    Text("${track.upVotes}", style = MaterialTheme.typography.labelLarge)
                    VoteToggle(
                        track = track,
                        vote = TrackVote.DOWN,
                        enabled = enabled,
                        onVote = onVote,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                    Text("${track.downVotes}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (onExport != null || onShare != null || track.isMine) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.track_actions))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (onExport != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.track_export)) }, onClick = {
                            menuOpen = false
                            onExport()
                        })
                    }
                    if (onShare != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.track_share_link)) }, onClick = {
                            menuOpen = false
                            onShare()
                        })
                    }
                    if (track.isMine) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.track_delete)) }, enabled = enabled, onClick = {
                            menuOpen = false
                            onDelete()
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun VoteToggle(
    track: CommunityTrack,
    vote: TrackVote,
    enabled: Boolean,
    onVote: (TrackVote) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = track.myVote == vote
    val up = vote == TrackVote.UP
    val description = if (up) {
        stringResource(R.string.track_vote_up_description, track.upVotes)
    } else {
        stringResource(R.string.track_vote_down_description, track.downVotes)
    }
    IconToggleButton(
        checked = selected,
        onCheckedChange = { onVote(vote) },
        enabled = enabled,
        modifier = modifier.semantics { contentDescription = description },
    ) {
        Icon(
            imageVector = when {
                up && selected -> Icons.Filled.ThumbUp
                up -> Icons.Outlined.ThumbUp
                selected -> Icons.Filled.ThumbDown
                else -> Icons.Outlined.ThumbDown
            },
            contentDescription = null,
            tint = when {
                !selected -> LocalDcColors.current.textSecondary
                up -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.error
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

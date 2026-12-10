package fr.descentecanyon.app.ui.canyon

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CommunityTrack
import fr.descentecanyon.app.domain.model.TrackRole
import fr.descentecanyon.app.domain.model.TrackStanding
import fr.descentecanyon.app.ui.common.localizedDateFormatter
import fr.descentecanyon.app.ui.design.LocalDcColors

@Composable
internal fun trackRoleLabel(role: TrackRole): String = stringResource(
    when (role) {
        TrackRole.APPROACH -> R.string.track_role_approach
        TrackRole.RETURN -> R.string.track_role_return
        TrackRole.ESCAPE -> R.string.track_role_escape
        TrackRole.FULL -> R.string.track_role_full
    },
)

@Composable
internal fun trackRoleHint(role: TrackRole): String = stringResource(
    when (role) {
        TrackRole.APPROACH -> R.string.track_role_approach_hint
        TrackRole.RETURN -> R.string.track_role_return_hint
        TrackRole.ESCAPE -> R.string.track_role_escape_hint
        TrackRole.FULL -> R.string.track_role_full_hint
    },
)

@Composable
internal fun trackStandingLabel(track: CommunityTrack): String = stringResource(
    when {
        track.isReference -> R.string.track_standing_reference
        track.standing == TrackStanding.ENDORSED -> R.string.track_standing_endorsed
        track.standing == TrackStanding.DISPUTED -> R.string.track_standing_disputed
        track.standing == TrackStanding.DISCREDITED -> R.string.track_standing_discredited
        else -> R.string.track_standing_new
    },
)

@Composable
internal fun trackStandingColor(standing: TrackStanding): Color = when (standing) {
    TrackStanding.ENDORSED -> MaterialTheme.colorScheme.primary
    TrackStanding.DISPUTED, TrackStanding.DISCREDITED -> MaterialTheme.colorScheme.error
    TrackStanding.NEW -> LocalDcColors.current.textSecondary
}

@Composable
internal fun trackLength(track: CommunityTrack): String {
    val locale = LocalConfiguration.current.locales[0]
    return if (track.lengthMeters < 1_000) {
        stringResource(R.string.track_length_m, track.lengthMeters)
    } else {
        stringResource(R.string.track_length_km, String.format(locale, "%.1f", track.lengthMeters / 1_000.0))
    }
}

/** "2,1 km · D+ 195 m · D− 12 m · relevée en juin 2026". */
@Composable
internal fun trackFacts(track: CommunityTrack): String {
    val locale = LocalConfiguration.current.locales[0]
    val parts = buildList {
        add(trackLength(track))
        track.ascentMeters?.takeIf { it > 0 }?.let { add(stringResource(R.string.track_ascent, it)) }
        track.descentMeters?.takeIf { it > 0 }?.let { add(stringResource(R.string.track_descent, it)) }
        track.recordedMonth?.let { month ->
            add(stringResource(R.string.track_recorded, month.atDay(1).format(localizedDateFormatter(locale, "yMMMM"))))
        }
    }
    return parts.joinToString(" · ")
}

package fr.descentecanyon.app.ui.search

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.DriveTimeSource
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.model.haversineKm
import fr.descentecanyon.app.ui.common.formatDistanceKm
import fr.descentecanyon.app.ui.components.CanyonCardInfo
import fr.descentecanyon.app.ui.components.formatDurationMinutes

/** "≈ 15 min" by road from the place of the stay, at the end of the place line of its card. */
@Composable
internal fun driveInfo(pick: SearchStayPick, canyon: CanyonSearchItem): CanyonCardInfo? {
    val drive = pick.driveTo(canyon) ?: return null
    val minutes = formatDurationMinutes(drive.minutes)
    val estimated = drive.source == DriveTimeSource.ESTIMATE
    return CanyonCardInfo(
        icon = Icons.Default.DirectionsCar,
        text = if (estimated) "≈ $minutes" else minutes,
        description = stringResource(if (estimated) R.string.stay_drive_estimate else R.string.stay_drive, minutes),
    )
}

/** "12 km" in a straight line from the user, once their position is known. */
@Composable
internal fun distanceInfo(criteria: SearchCriteria, canyon: CanyonSearchItem): CanyonCardInfo? {
    val latitude = criteria.userLatitude ?: return null
    val longitude = criteria.userLongitude ?: return null
    val canyonLatitude = canyon.representativeLat ?: return null
    val canyonLongitude = canyon.representativeLng ?: return null
    val text = formatDistanceKm(haversineKm(latitude, longitude, canyonLatitude, canyonLongitude), LocalLocale.current.platformLocale)
    return CanyonCardInfo(icon = Icons.Default.NearMe, text = text, description = stringResource(R.string.search_distance_away, text))
}

package fr.descentecanyon.app.ui.welcome

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AuthState
import fr.descentecanyon.app.domain.model.Tour
import fr.descentecanyon.app.domain.model.TourPage
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcSelectField
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.zoneFieldValue
import fr.descentecanyon.app.ui.location.hasLocationPermission

/** A line of a page: what else it brings, after its main text. */
private data class TourPoint(val icon: ImageVector, val text: String)

/** One page: its picture, a title, a text, a few points; the area and the account pages ask for them. */
@Composable
internal fun TourPageContent(
    page: TourPage,
    tour: Tour,
    zoneState: OnboardingTourUiState,
    authState: AuthState,
    onChooseZone: () -> Unit,
    onLogin: () -> Unit,
    horizontalPadding: Dp,
) {
    val colors = LocalDcColors.current
    val appName = stringResource(R.string.app_name)
    val title: String
    val body: String
    val points: List<TourPoint>
    when (page) {
        TourPage.WELCOME -> {
            title = stringResource(R.string.tour_welcome_title, appName)
            body = stringResource(R.string.tour_welcome_body)
            points = emptyList()
        }

        TourPage.FIND -> {
            title = stringResource(R.string.tour_find_title)
            body = stringResource(R.string.tour_find_body, stringResource(R.string.tab_explore))
            points = listOf(
                TourPoint(Icons.Default.WaterDrop, stringResource(R.string.tour_find_point_flow)),
                TourPoint(Icons.Default.CloudOff, stringResource(R.string.tour_find_point_offline)),
            )
        }

        TourPage.CANYON_MAP -> {
            title = stringResource(R.string.tour_map_title)
            body = stringResource(R.string.tour_map_body, stringResource(R.string.show_map_points))
            points = listOf(
                TourPoint(
                    Icons.Default.Layers,
                    stringResource(
                        R.string.tour_map_point_watershed,
                        stringResource(R.string.map_layers),
                        stringResource(R.string.map_watershed),
                    ),
                ),
                TourPoint(Icons.Default.Route, stringResource(R.string.tour_map_point_tracks)),
            )
        }

        TourPage.HOME_FEED -> {
            title = stringResource(R.string.tour_feed_title)
            body =
                stringResource(R.string.tour_feed_body, stringResource(R.string.home_feed_debits), stringResource(R.string.home_feed_forum))
            points = listOf(TourPoint(Icons.Default.NotificationsActive, stringResource(R.string.tour_feed_point_follow)))
        }

        TourPage.SAFETY -> {
            title = stringResource(R.string.tour_safety_title)
            body = stringResource(R.string.tour_safety_body, stringResource(R.string.outing_plan_action))
            points = listOf(
                TourPoint(Icons.Default.CalendarMonth, stringResource(R.string.tour_safety_point_stay)),
                TourPoint(Icons.Default.Sos, stringResource(R.string.tour_safety_point_sos)),
            )
        }

        TourPage.ZONE -> {
            title = stringResource(R.string.tour_zone_title)
            body = stringResource(R.string.tour_zone_body)
            points = emptyList()
        }

        TourPage.ACCOUNT -> {
            title = stringResource(R.string.tour_account_title)
            body = stringResource(R.string.tour_account_body)
            points = emptyList()
        }

        TourPage.NEW_NAVIGATION -> {
            title = stringResource(R.string.tour_new_navigation_title, appName)
            body = stringResource(R.string.tour_new_navigation_body)
            points = listOf(
                TourPoint(Icons.Default.Home, stringResource(R.string.tour_new_tab_home, stringResource(R.string.tab_home))),
                TourPoint(Icons.Default.Explore, stringResource(R.string.tour_new_tab_explore, stringResource(R.string.tab_explore))),
                TourPoint(Icons.Default.Hiking, stringResource(R.string.tour_new_tab_outings, stringResource(R.string.tab_outings))),
                TourPoint(Icons.Default.Favorite, stringResource(R.string.tour_new_tab_favorites, stringResource(R.string.tab_favorites))),
                TourPoint(Icons.Default.Person, stringResource(R.string.tour_new_tab_me, stringResource(R.string.tab_me))),
            )
        }

        TourPage.NEW_EXPLORE -> {
            title = stringResource(R.string.tour_new_explore_title)
            body = stringResource(R.string.tour_new_explore_body, stringResource(R.string.tab_explore))
            points = listOf(TourPoint(Icons.Default.WaterDrop, stringResource(R.string.tour_new_explore_point_flow)))
        }

        TourPage.NEW_CANYON_PAGE -> {
            title = stringResource(R.string.tour_new_canyon_title)
            body = stringResource(
                R.string.tour_new_canyon_body,
                stringResource(R.string.outing_plan_action),
                stringResource(R.string.canyon_action_report_debit),
            )
            points = listOf(
                TourPoint(Icons.Default.CalendarMonth, stringResource(R.string.tour_new_canyon_point_season)),
                TourPoint(Icons.Default.Photo, stringResource(R.string.tour_new_canyon_point_photo)),
            )
        }

        TourPage.NEW_OUTINGS -> {
            title = stringResource(R.string.tour_new_outings_title)
            body = stringResource(R.string.tour_new_outings_body, stringResource(R.string.tab_outings))
            points = listOf(
                TourPoint(Icons.Default.QrCode2, stringResource(R.string.tour_new_outings_point_share)),
                TourPoint(Icons.AutoMirrored.Filled.MenuBook, stringResource(R.string.tour_new_outings_point_logbook)),
            )
        }

        TourPage.NEW_ME -> {
            title = stringResource(R.string.tour_new_me_title)
            body = stringResource(R.string.tour_new_me_body, stringResource(R.string.tab_me))
            points = listOf(
                TourPoint(Icons.Default.AddLocationAlt, stringResource(R.string.tour_new_me_point_propose)),
                TourPoint(
                    Icons.Default.Lightbulb,
                    stringResource(
                        R.string.tour_new_me_point_feedback,
                        stringResource(R.string.feedback_title),
                        stringResource(R.string.tab_me),
                    ),
                ),
            )
        }
    }
    val badge = when {
        tour != Tour.WHATS_NEW || page == TourPage.NEW_NAVIGATION -> null
        page == TourPage.HOME_FEED || page == TourPage.ACCOUNT -> stringResource(R.string.tour_badge_tip)
        else -> stringResource(R.string.tour_badge_new)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // A short screen keeps room for the text: the picture takes a bit more than a third of the page,
        // a quarter where the page asks something (its buttons stay in sight).
        val asks = page == TourPage.ZONE || page == TourPage.ACCOUNT
        val pictureHeight = (maxHeight * if (asks) 0.24f else 0.38f).coerceIn(if (asks) 96.dp else 120.dp, 260.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TourIllustration(page = page, modifier = Modifier.fillMaxWidth().height(pictureHeight))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                badge?.let { TourBadge(it) }
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(body, style = MaterialTheme.typography.bodyLarge, color = colors.textSecondary)
            }
            points.forEach { point -> TourPointRow(point) }
            when (page) {
                TourPage.ZONE -> ZoneSettings(zoneState = zoneState, onChooseZone = onChooseZone)
                TourPage.ACCOUNT -> AccountSetting(authState = authState, onLogin = onLogin)
                else -> Unit
            }
        }
    }
}

@Composable
private fun TourBadge(text: String) {
    val colors = LocalDcColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = colors.primaryAction,
        modifier = Modifier
            .background(colors.primaryAction.copy(alpha = 0.14f), LocalDcShapes.current.pill)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun TourPointRow(point: TourPoint) {
    val colors = LocalDcColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier.size(36.dp).background(colors.primaryAction.copy(alpha = 0.14f), LocalDcShapes.current.pill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(point.icon, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(20.dp))
        }
        Text(point.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(top = 6.dp))
    }
}

/** The area (the latest reports of the home screen and the map open there) and the position, explained. */
@Composable
private fun ZoneSettings(zoneState: OnboardingTourUiState, onChooseZone: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalDcColors.current
    var hasLocation by rememberSaveable { mutableStateOf(context.hasLocationPermission()) }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        hasLocation = granted.values.any { it }
    }
    DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
        Text(stringResource(R.string.welcome_zone_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.welcome_zone_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        DcSelectField(
            icon = Icons.Default.Place,
            label = stringResource(R.string.zone_filter_title),
            value = zoneFieldValue(zoneState.selectedCountry, zoneState.selectedSubdivision),
            isActive = zoneState.selectedCountry != null,
            enabled = zoneState.zones.isNotEmpty(),
            onClick = onChooseZone,
        )
    }
    DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
        Text(
            stringResource(R.string.welcome_location_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            stringResource(R.string.welcome_location_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (hasLocation) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = colors.primaryAction)
                Text(stringResource(R.string.welcome_location_allowed), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            OutlinedButton(
                onClick = {
                    locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                },
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.welcome_location_allow), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** The site account, optional: logged in here, or later from Moi. */
@Composable
private fun AccountSetting(authState: AuthState, onLogin: () -> Unit) {
    val colors = LocalDcColors.current
    when (authState) {
        is AuthState.Connected -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = colors.primaryAction)
            Text(stringResource(R.string.tour_account_linked, authState.username), style = MaterialTheme.typography.bodyLarge)
        }

        else -> Button(onClick = onLogin, enabled = authState != AuthState.Loading) {
            Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.debit_login_prompt_button), modifier = Modifier.padding(start = 8.dp))
        }
    }
    Text(
        stringResource(R.string.tour_account_without, stringResource(R.string.tab_me)),
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
    )
}

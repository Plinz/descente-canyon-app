package fr.descentecanyon.app.ui.search

import android.Manifest
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import fr.descentecanyon.app.domain.model.SearchSortField
import fr.descentecanyon.app.ui.location.hasLocationPermission
import fr.descentecanyon.app.ui.location.loadCurrentDeviceLocation
import fr.descentecanyon.app.ui.location.requestLocationSettings

/** The position of the user for the list: asked for, and the sort by distance that waits for it. */
internal class SearchLocation(
    /** Asks for the permission and the settings if needed, then looks the position up. */
    val request: (applyDistanceSortWhenReady: Boolean) -> Unit,
    /** Another sort was picked: the one by distance is not applied when the position comes. */
    val cancelDistanceSort: () -> Unit,
)

/**
 * Also looks the position up at once, without a prompt, when it is already allowed: the canyons
 * around the user are then listed. Not for a stay, whose distances start from its place.
 */
@Composable
internal fun rememberSearchLocation(viewModel: SearchViewModel, knownLatitude: Double?): SearchLocation {
    val context = LocalContext.current
    var pendingDistanceSort by rememberSaveable { mutableStateOf(false) }

    fun startLocationLookup() {
        viewModel.onLocationLookupStarted()
        loadCurrentDeviceLocation(
            context = context,
            onLocation = { latitude, longitude ->
                viewModel.onUserLocationUpdated(latitude, longitude)
                if (pendingDistanceSort) {
                    viewModel.onSortSelected(SearchSortField.DISTANCE)
                    pendingDistanceSort = false
                }
            },
            onUnavailable = {
                viewModel.onLocationUnavailable()
                pendingDistanceSort = false
            },
        )
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startLocationLookup()
        } else {
            viewModel.onLocationUnavailable()
            pendingDistanceSort = false
        }
    }

    fun requestLocationWithSettingsCheck() {
        requestLocationSettings(
            context = context,
            onEnabled = ::startLocationLookup,
            onResolutionRequired = { request -> settingsLauncher.launch(request) },
            onUnavailable = {
                viewModel.onLocationUnavailable()
                pendingDistanceSort = false
            },
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onLocationPermissionResult(granted)
        if (granted) {
            requestLocationWithSettingsCheck()
        } else {
            pendingDistanceSort = false
        }
    }

    LaunchedEffect(Unit) {
        if (context.hasLocationPermission()) {
            viewModel.onLocationPermissionResult(true)
            if (!viewModel.isStayPick && knownLatitude == null) {
                viewModel.onLocationLookupStarted()
                loadCurrentDeviceLocation(
                    context = context,
                    onLocation = viewModel::onUserLocationUpdated,
                    onUnavailable = viewModel::onLocationLookupEnded,
                )
            }
        }
    }

    return SearchLocation(
        request = { applyDistanceSortWhenReady ->
            if (applyDistanceSortWhenReady) pendingDistanceSort = true

            if (!context.hasLocationPermission()) {
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ),
                )
            } else {
                viewModel.onLocationPermissionResult(true)
                requestLocationWithSettingsCheck()
            }
        },
        cancelDistanceSort = { pendingDistanceSort = false },
    )
}

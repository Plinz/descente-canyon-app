package fr.descentecanyon.app.ui.map

import android.Manifest
import android.app.Activity
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import fr.descentecanyon.app.ui.location.hasLocationPermission
import fr.descentecanyon.app.ui.location.loadCurrentDeviceLocation
import fr.descentecanyon.app.ui.location.requestLocationSettings

/**
 * The position of the user on the map: looked up at the first opening when already allowed, and by
 * the location button (the returned function), which asks for the permission and the settings.
 */
@Composable
internal fun rememberExploreMapLocation(
    viewModel: MapViewModel,
    isFirstOpen: Boolean,
    /** A stay centres on its place, not on the user. */
    focusKnownLocation: Boolean,
    /** Opened on a search (a name, filters): the map shows its canyons, the user is only marked. */
    openedOnSearch: Boolean,
    onUserLocated: (Double, Double) -> Unit,
): () -> Unit {
    val context = LocalContext.current

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            focusAroundUserFromDevice(context, viewModel, onUserLocated)
        } else {
            viewModel.onLocationUnavailable()
        }
    }

    fun focusAroundUserWithSettingsCheck() {
        requestLocationSettings(
            context = context,
            onEnabled = { focusAroundUserFromDevice(context, viewModel, onUserLocated) },
            onResolutionRequired = { request -> settingsLauncher.launch(request) },
            onUnavailable = viewModel::onLocationUnavailable,
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onLocationPermissionResult(granted)
        if (granted) {
            focusAroundUserWithSettingsCheck()
        }
    }

    LaunchedEffect(Unit) {
        if (context.hasLocationPermission()) {
            viewModel.onLocationPermissionResult(true)
        }
        // A map never moved centres on the user when the position is already allowed and on: no
        // permission or "turn on location" prompt nobody asked for.
        if (isFirstOpen && !focusKnownLocation) {
            viewModel.onFirstOpenHandled()
            if (context.hasLocationPermission()) {
                if (!openedOnSearch) viewModel.onLocationLookupStarted()
                loadCurrentDeviceLocation(
                    context = context,
                    onLocation = { latitude, longitude ->
                        if (openedOnSearch) {
                            viewModel.onKnownUserLocation(latitude, longitude)
                        } else {
                            viewModel.focusAroundUser(latitude, longitude)
                        }
                        onUserLocated(latitude, longitude)
                    },
                    onUnavailable = viewModel::onFirstPositionUnavailable,
                )
            }
        }
    }

    return {
        if (context.hasLocationPermission()) {
            viewModel.onLocationPermissionResult(true)
            focusAroundUserWithSettingsCheck()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }
}

private fun focusAroundUserFromDevice(context: Context, viewModel: MapViewModel, onUserLocated: (Double, Double) -> Unit) {
    viewModel.onLocationLookupStarted()
    loadCurrentDeviceLocation(
        context = context,
        onLocation = { latitude, longitude ->
            viewModel.focusAroundUser(latitude, longitude)
            onUserLocated(latitude, longitude)
        },
        onUnavailable = viewModel::onLocationUnavailable,
    )
}

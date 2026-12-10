package fr.descentecanyon.app.ui.canyon

import android.Manifest
import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.location.hasLocationPermission
import fr.descentecanyon.app.ui.location.observeDeviceLocation
import fr.descentecanyon.app.ui.location.requestLocationSettings
import fr.descentecanyon.app.ui.map.UserTrackingMode
import kotlin.math.abs

internal data class DeviceLocation(val latitude: Double, val longitude: Double)

internal data class DeviceHeading(val degrees: Double?, val isAvailable: Boolean)

/**
 * The position of the user on the map of a canyon and how the camera follows it: what the location
 * button cycles through, the permission and settings dialogs it needs, the compass.
 */
internal class MapLocation(
    val trackingMode: UserTrackingMode,
    val userLocation: DeviceLocation?,
    val heading: DeviceHeading,
    val resetNorthRequestId: Int,
    /** The location button: follow the position, then the compass heading, then back to north up. */
    val cycle: () -> Unit,
    /** The camera is moved by hand, or goes elsewhere: it stops following the user. */
    val stopFollowing: () -> Unit,
    /** The camera was turned back to north while following the heading: it follows the position only. */
    val onCameraBearingChanged: (Double) -> Unit,
)

/** What the location needs to tell the user (denied permission, no sensor...) goes to [onMessage]. */
@Composable
internal fun rememberMapLocation(canyonId: Int, onMessage: (String) -> Unit): MapLocation {
    val context = LocalContext.current
    val resources = LocalResources.current
    var permissionGranted by remember(canyonId) { mutableStateOf(context.hasLocationPermission()) }
    var trackingModeName by rememberSaveable(canyonId) { mutableStateOf(UserTrackingMode.NONE.name) }
    var pendingTrackingModeName by remember { mutableStateOf(UserTrackingMode.LOCATION.name) }
    var userLocation by remember { mutableStateOf<DeviceLocation?>(null) }
    var resetNorthRequestId by remember { mutableIntStateOf(0) }
    val trackingMode = UserTrackingMode.entries.firstOrNull { it.name == trackingModeName } ?: UserTrackingMode.NONE
    val heading = rememberDeviceHeading(enabled = trackingMode != UserTrackingMode.NONE)

    fun applyLocationRequest() {
        trackingModeName = pendingTrackingModeName
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            applyLocationRequest()
        } else {
            onMessage(resources.getString(R.string.map_location_settings_unavailable))
        }
    }

    fun verifyLocationSettings() {
        requestLocationSettings(
            context = context,
            onEnabled = ::applyLocationRequest,
            onResolutionRequired = { request -> settingsLauncher.launch(request) },
            onUnavailable = { onMessage(resources.getString(R.string.map_location_settings_unavailable)) },
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        permissionGranted = granted
        if (granted) {
            verifyLocationSettings()
        } else {
            onMessage(resources.getString(R.string.map_location_permission_denied))
        }
    }

    fun activateLocationMode(mode: UserTrackingMode) {
        pendingTrackingModeName = mode.name
        if (context.hasLocationPermission()) {
            permissionGranted = true
            verifyLocationSettings()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    DisposableEffect(permissionGranted) {
        if (!permissionGranted) {
            onDispose {}
        } else {
            val stopObserving = observeDeviceLocation(
                context = context,
                onLocation = { latitude, longitude -> userLocation = DeviceLocation(latitude, longitude) },
            )
            onDispose(stopObserving)
        }
    }

    return MapLocation(
        trackingMode = trackingMode,
        userLocation = userLocation,
        heading = heading,
        resetNorthRequestId = resetNorthRequestId,
        cycle = {
            when (trackingMode) {
                UserTrackingMode.NONE -> activateLocationMode(UserTrackingMode.LOCATION)

                UserTrackingMode.LOCATION -> {
                    if (!heading.isAvailable) {
                        onMessage(resources.getString(R.string.map_heading_unavailable))
                    } else {
                        activateLocationMode(UserTrackingMode.HEADING)
                    }
                }

                UserTrackingMode.HEADING -> {
                    trackingModeName = UserTrackingMode.LOCATION.name
                    resetNorthRequestId += 1
                }
            }
        },
        stopFollowing = {
            if (trackingModeName != UserTrackingMode.NONE.name) {
                trackingModeName = UserTrackingMode.NONE.name
            }
        },
        onCameraBearingChanged = { bearing ->
            if (
                trackingMode == UserTrackingMode.HEADING &&
                angularDifference(bearing, 0.0) < 2.0 &&
                heading.degrees?.let { angularDifference(it, 0.0) > 5.0 } == true
            ) {
                trackingModeName = UserTrackingMode.LOCATION.name
            }
        },
    )
}

@Composable
private fun rememberDeviceHeading(enabled: Boolean): DeviceHeading {
    val context = LocalContext.current
    val sensorManager = remember(context) {
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }
    val rotationVectorSensor = remember(sensorManager) {
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    }
    var headingDegrees by remember { mutableStateOf<Double?>(null) }

    DisposableEffect(enabled, rotationVectorSensor, sensorManager) {
        if (!enabled || rotationVectorSensor == null) {
            onDispose {}
        } else {
            val rotationMatrix = FloatArray(9)
            val adjustedRotationMatrix = FloatArray(9)
            val orientation = FloatArray(3)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    val displayRotation = context.displayRotation()
                    val axes = displayAxes(displayRotation)
                    SensorManager.remapCoordinateSystem(
                        rotationMatrix,
                        axes.first,
                        axes.second,
                        adjustedRotationMatrix,
                    )
                    SensorManager.getOrientation(adjustedRotationMatrix, orientation)
                    val nextHeading = normalizeHeading(Math.toDegrees(orientation[0].toDouble()))
                    val currentHeading = headingDegrees
                    val smoothedHeading = currentHeading?.let { smoothHeading(it, nextHeading) } ?: nextHeading
                    if (currentHeading == null || angularDifference(currentHeading, smoothedHeading) >= 2.0) {
                        headingDegrees = smoothedHeading
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensorManager.registerListener(listener, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
            onDispose { sensorManager.unregisterListener(listener) }
        }
    }

    return DeviceHeading(degrees = headingDegrees, isAvailable = rotationVectorSensor != null)
}

private fun displayAxes(rotation: Int): Pair<Int, Int> = when (rotation) {
    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
}

private fun Context.displayRotation(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    display.rotation
} else {
    @Suppress("DEPRECATION")
    (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
}

internal fun normalizeHeading(degrees: Double): Double = (degrees % 360.0 + 360.0) % 360.0

internal fun smoothHeading(current: Double, target: Double): Double {
    val difference = ((target - current + 540.0) % 360.0) - 180.0
    return normalizeHeading(current + difference * 0.22)
}

internal fun angularDifference(first: Double, second: Double): Double = abs(((second - first + 540.0) % 360.0) - 180.0)

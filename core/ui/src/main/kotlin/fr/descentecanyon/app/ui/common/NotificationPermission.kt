package fr.descentecanyon.app.ui.common

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Whether the runtime notification permission (Android 13+) still has to be requested. */
fun Context.needsNotificationPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

/**
 * Runs a "follow" toggle, asking first for the notification permission when it is missing: a follow
 * without notifications would silently bring nothing. Unfollowing ([isFollowed] true) never asks.
 */
@Composable
fun rememberFollowWithNotificationPermission(): (isFollowed: Boolean, toggle: () -> Unit) -> Unit {
    val context = LocalContext.current
    var pendingToggle by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Followed either way: the user can still read the activity in the notification center.
        pendingToggle?.invoke()
        pendingToggle = null
    }
    return { isFollowed, toggle ->
        if (!isFollowed && context.needsNotificationPermission()) {
            pendingToggle = toggle
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            toggle()
        }
    }
}

/** The notification settings page of the app: where the permission can be given back once Android stopped asking. */
fun Context.openNotificationSettings() {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No settings screen to open: nothing else to offer.
    }
}

/** Whether the notifications are allowed, read again each time the screen comes back (the user may have used the settings). */
@Composable
fun rememberNotificationsGranted(): State<Boolean> {
    val context = LocalContext.current
    val granted = remember(context) { mutableStateOf(!context.needsNotificationPermission()) }
    LifecycleResumeEffect(context) {
        granted.value = !context.needsNotificationPermission()
        onPauseOrDispose { }
    }
    return granted
}

/**
 * A request for the notification permission that never ends in a dead button: after two refusals Android
 * answers at once without showing anything, and the settings page is opened instead ([granted] then comes
 * from [rememberNotificationsGranted] when the screen comes back).
 */
@Composable
fun rememberNotificationPermissionRequest(onResult: (granted: Boolean) -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    var askedAt by remember { mutableLongStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val answeredAtOnce = SystemClock.elapsedRealtime() - askedAt < NO_DIALOG_SHOWN_MS
        if (!granted && answeredAtOnce) context.openNotificationSettings()
        onResult(granted)
    }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askedAt = SystemClock.elapsedRealtime()
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.openNotificationSettings()
        }
    }
}

/** A person needs more than this to read the dialog and answer: a faster refusal came without any dialog. */
private const val NO_DIALOG_SHOWN_MS = 400L

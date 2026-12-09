package fr.descentecanyon.app.ui.outing

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.ui.location.DeviceFix
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** What to text the rescuers or a relative: canyon, position, closest point, the report and a map link. */
internal fun emergencyMessage(resources: Resources, state: EmergencyUiState, fix: DeviceFix, locale: Locale): String {
    val canyon = state.canyon
    val latitude = fix.latitude.format5()
    val longitude = fix.longitude.format5()
    val lines = listOfNotNull(
        // Far from the canyon shown, the position alone says where help is needed.
        canyon?.takeIf {
            state.isAtCanyon
        }?.let { resources.getString(R.string.emergency_sms_canyon, it.name, it.place.ifBlank { it.country }) }
            ?: resources.getString(R.string.emergency_sms_no_canyon),
        resources.getString(
            R.string.emergency_sms_position,
            "$latitude, $longitude",
            fix.accuracyMeters?.roundToInt() ?: 0,
            formatTime(fix.timeEpochMs, locale),
        ),
        state.nearestPoint?.let { nearest ->
            val label = resources.getString(pointTypeLabel(nearest.point.type))
            resources.getString(R.string.emergency_sms_nearest, formatDistance(nearest.distanceMeters ?: 0, locale), label)
        },
    ) + reportMessageLines(resources, state.report, state.peopleOnSite, locale)
    return (lines + "https://www.openstreetmap.org/?mlat=$latitude&mlon=$longitude#map=16/$latitude/$longitude").joinToString("\n")
}

/**
 * Prefills the number in a dialer: no permission needed, and the user confirms the call. Over the
 * lock screen, the system emergency dialer takes emergency numbers without unlocking.
 */
internal fun dial(context: Context, number: String, isDeviceLocked: Boolean, unavailableMessage: String) {
    val uri = "tel:$number".toUri()
    val intents = listOfNotNull(
        Intent(EMERGENCY_DIALER_ACTION, uri).takeIf { isDeviceLocked },
        Intent(Intent.ACTION_DIAL, uri),
    )
    val started = intents.any { intent ->
        try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
    if (!started) Toast.makeText(context, unavailableMessage, Toast.LENGTH_LONG).show()
}

internal fun sendSms(context: Context, message: String) {
    val intent = Intent(Intent.ACTION_SENDTO, "smsto:".toUri()).putExtra("sms_body", message)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        share(context, message)
    }
}

internal fun share(context: Context, message: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
    try {
        context.startActivity(Intent.createChooser(send, context.getString(R.string.emergency_share)))
    } catch (_: ActivityNotFoundException) {
        copyToClipboard(context, message)
    }
}

/** Opens the point in a maps app: offline ones (OsmAnd, Organic Maps...) guide without network. */
internal fun navigateTo(context: Context, point: GeoPoint, label: String) {
    val coordinates = "${point.latitude.format5()},${point.longitude.format5()}"
    val uri = "geo:$coordinates?q=$coordinates(${Uri.encode(label)})".toUri()
    try {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), context.getString(R.string.navigate_chooser_title)))
    } catch (_: ActivityNotFoundException) {
        copyToClipboard(context, coordinates)
    }
}

internal fun copyToClipboard(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("coordinates", text))
    // Android 13+ confirms clipboard writes itself.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

internal fun formatTime(epochMs: Long, locale: Locale): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    .withLocale(locale)
    .format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

/** "350 m" below a kilometre, "1,2 km" below ten, "504 km" beyond. */
internal fun formatDistance(meters: Int, locale: Locale): String = when {
    meters < 1_000 -> "${(meters / 10.0).roundToInt() * 10} m"
    meters < 10_000 -> String.format(locale, "%.1f km", meters / 1000.0)
    else -> "${(meters / 1000.0).roundToInt()} km"
}

/** "45° 10.806' N, 5° 29.466' E": the format of many rescue services and paper maps. */
internal fun toDegreesMinutes(latitude: Double, longitude: Double): String {
    fun part(value: Double, positive: Char, negative: Char): String {
        val absolute = abs(value)
        val degrees = absolute.toInt()
        val minutes = (absolute - degrees) * 60
        return String.format(Locale.ROOT, "%d° %06.3f' %c", degrees, minutes, if (value >= 0) positive else negative)
    }
    return "${part(latitude, 'N', 'S')}, ${part(longitude, 'E', 'W')}"
}

/** Opens the dialer of the lock screen "Emergency call" button (AOSP and most phones). */
private const val EMERGENCY_DIALER_ACTION = "com.android.phone.EmergencyDialer.DIAL"

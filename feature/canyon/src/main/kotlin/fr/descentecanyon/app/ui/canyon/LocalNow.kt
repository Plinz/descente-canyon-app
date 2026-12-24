package fr.descentecanyon.app.ui.canyon

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import fr.descentecanyon.app.domain.model.HourlyPrecipitation
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

/**
 * The time in [zone], to the minute, which goes on while the page stays open: the past and coming
 * hours of a forecast, and "today", must not stay those of the moment it was opened.
 */
@Composable
internal fun rememberNow(zone: ZoneId): LocalDateTime {
    val lifecycleOwner = LocalLifecycleOwner.current
    var now by remember(zone) { mutableStateOf(currentMinute(zone)) }
    LaunchedEffect(zone, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = currentMinute(zone)
                delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
            }
        }
    }
    return now
}

private fun currentMinute(zone: ZoneId): LocalDateTime = LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES)

/** The rain of [hours]: "at least" when some have no value, "--" when none has. */
@Composable
internal fun rainTotalText(hours: List<HourlyPrecipitation>, totalMm: Double): String = when {
    hours.none { it.precipitationMm != null } -> "--"
    hours.any { it.precipitationMm == null } -> "≥ ${formatRainMm(totalMm)}"
    else -> formatRainMm(totalMm)
}

private const val MINUTE_MS = 60_000L

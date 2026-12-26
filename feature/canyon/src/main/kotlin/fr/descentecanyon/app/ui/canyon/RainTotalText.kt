package fr.descentecanyon.app.ui.canyon

import androidx.compose.runtime.Composable
import fr.descentecanyon.app.domain.model.HourlyPrecipitation

/** The rain of [hours]: "at least" when some have no value, "--" when none has. */
@Composable
internal fun rainTotalText(hours: List<HourlyPrecipitation>, totalMm: Double): String = when {
    hours.none { it.precipitationMm != null } -> "--"
    hours.any { it.precipitationMm == null } -> "≥ ${formatRainMm(totalMm)}"
    else -> formatRainMm(totalMm)
}

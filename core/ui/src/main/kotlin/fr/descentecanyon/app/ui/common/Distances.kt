package fr.descentecanyon.app.ui.common

import java.util.Locale

/** "3,4 km", "27 km": a tenth below ten kilometres, whole kilometres above. */
fun formatDistanceKm(distanceKm: Double, locale: Locale): String = if (distanceKm < 10.0) {
    String.format(locale, "%.1f km", distanceKm)
} else {
    String.format(locale, "%.0f km", distanceKm)
}

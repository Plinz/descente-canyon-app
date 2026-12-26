package fr.descentecanyon.app.ui.components

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.VigilanceLevel
import fr.descentecanyon.app.domain.model.VigilancePhenomenon
import fr.descentecanyon.app.domain.model.VigilanceWarning
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Météo-France's own colours, the same in both themes: the level is known by them. */
val VigilanceLevel.color: Color
    get() = when (this) {
        VigilanceLevel.YELLOW -> Color(0xFFFFE600)
        VigilanceLevel.ORANGE -> Color(0xFFFF9900)
        VigilanceLevel.RED -> Color(0xFFCC0000)
    }

/** Of a text or an icon on [color]. */
val VigilanceLevel.onColor: Color get() = if (this == VigilanceLevel.RED) Color.White else Color(0xFF122029)

val VigilanceGreen = Color(0xFF31AA35)

@StringRes
private fun levelRes(level: VigilanceLevel): Int = when (level) {
    VigilanceLevel.YELLOW -> R.string.vigilance_level_yellow
    VigilanceLevel.ORANGE -> R.string.vigilance_level_orange
    VigilanceLevel.RED -> R.string.vigilance_level_red
}

@StringRes
private fun phenomenonRes(phenomenon: VigilancePhenomenon): Int = when (phenomenon) {
    VigilancePhenomenon.STORM -> R.string.vigilance_storm
    VigilancePhenomenon.RAIN -> R.string.vigilance_rain
    VigilancePhenomenon.FLOOD -> R.string.vigilance_flood
}

/** "Vigilance jaune orages". */
fun vigilanceLabel(resources: Resources, warning: VigilanceWarning): String = resources.getString(
    R.string.vigilance_label,
    resources.getString(levelRes(warning.level)),
    resources.getString(phenomenonRes(warning.phenomenon)),
)

/**
 * "de 13:00 à 20:00", "jusqu'à 20:00" once started, "demain de 14:00 à minuit": the hours of [warning]
 * in mainland France, as said at [now].
 */
fun vigilanceHours(resources: Resources, warning: VigilanceWarning, now: Instant): String {
    val today = now.atZone(CanyonVigilance.ZONE).toLocalDate()
    val from = warning.from.atZone(CanyonVigilance.ZONE)
    val until = warning.until.atZone(CanyonVigilance.ZONE)
    val startDay = maxOf(from.toLocalDate(), today)
    val end = when {
        until.toLocalTime() == LocalTime.MIDNIGHT && until.toLocalDate() == startDay.plusDays(1) ->
            resources.getString(R.string.vigilance_midnight)

        until.toLocalDate().isAfter(startDay) -> resources.getString(R.string.vigilance_next_day, shortTime(resources, until.toLocalTime()))

        else -> shortTime(resources, until.toLocalTime())
    }
    if (!warning.from.isAfter(now)) return resources.getString(R.string.vigilance_hours_until, end)
    val hours = resources.getString(R.string.vigilance_hours_range, shortTime(resources, from.toLocalTime()), end)
    return if (startDay == today.plusDays(1)) resources.getString(R.string.vigilance_tomorrow, hours) else hours
}

/** The time of a bulletin: "06:00", "hier 16:00", or with its date. */
fun vigilanceIssuedAt(resources: Resources, issuedAt: Instant, now: Instant): String {
    val issued = issuedAt.atZone(CanyonVigilance.ZONE)
    val time = shortTime(resources, issued.toLocalTime())
    return when (issued.toLocalDate()) {
        now.atZone(CanyonVigilance.ZONE).toLocalDate() -> time
        now.atZone(CanyonVigilance.ZONE).toLocalDate().minusDays(1) -> resources.getString(R.string.vigilance_yesterday, time)
        else -> "${shortDate(resources, issued.toLocalDate())} $time"
    }
}

private fun shortTime(resources: Resources, time: LocalTime): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(resources.configuration.locales[0]).format(time)

private fun shortDate(resources: Resources, date: LocalDate): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(resources.configuration.locales[0]).format(date)

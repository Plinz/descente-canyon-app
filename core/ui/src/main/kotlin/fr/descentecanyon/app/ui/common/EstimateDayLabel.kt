package fr.descentecanyon.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import java.time.LocalDate
import java.time.format.TextStyle

/** The day of a flow estimate, [daysAhead] days from today: "Today", "Tomorrow", "Day after tomorrow", then its name. */
@Composable
fun estimateDayLabel(daysAhead: Int, date: LocalDate): String = when (daysAhead) {
    0 -> stringResource(R.string.prediction_today)

    1 -> stringResource(R.string.prediction_tomorrow)

    2 -> stringResource(R.string.prediction_day_after_tomorrow)

    else -> {
        val locale = LocalLocale.current.platformLocale
        date.dayOfWeek.getDisplayName(TextStyle.FULL, locale).replaceFirstChar { it.titlecase(locale) }
    }
}

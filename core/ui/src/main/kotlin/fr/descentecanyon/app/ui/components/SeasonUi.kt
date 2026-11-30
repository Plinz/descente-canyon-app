package fr.descentecanyon.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.MonthPeriod
import java.time.Month
import java.time.format.TextStyle

/**
 * One or two periods of the year in words, lower case to sit inside a sentence: "avril à octobre",
 * "mars à juin, octobre à décembre", "toute l'année". The canyon's Saison card and the off-season
 * warning of an outing tell the same months.
 */
@Composable
fun seasonPeriodsText(periods: List<MonthPeriod>): String {
    if (periods.singleOrNull()?.isAllYear == true) return stringResource(R.string.season_all_year)
    val texts = periods.map { periodText(it) }
    return if (texts.size == 1) texts.single() else stringResource(R.string.season_two_periods, texts[0], texts[1])
}

@Composable
private fun periodText(period: MonthPeriod): String = if (period.from == period.to) {
    monthName(period.from)
} else {
    stringResource(R.string.season_months, monthName(period.from), monthName(period.to))
}

@Composable
private fun monthName(month: Month): String = month.getDisplayName(TextStyle.FULL_STANDALONE, LocalLocale.current.platformLocale)

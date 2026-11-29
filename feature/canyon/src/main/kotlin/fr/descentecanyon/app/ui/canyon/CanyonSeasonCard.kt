package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.FlowSeason
import fr.descentecanyon.app.domain.model.MonthPeriod
import fr.descentecanyon.app.domain.model.MonthlyDebitProfile
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.ORDINAL_DEBIT_LEVELS
import fr.descentecanyon.app.ui.components.debitLevelColor
import fr.descentecanyon.app.ui.components.debitRangeWord
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * When the canyon is descended and with what flow, in the Conditions tab: the descents of each month
 * as bars split by the flow reported (the month of [today] outlined), then the months the flow is
 * usually correct when they are enough to tell it. Only the canyon's own descents ("Parcouru"),
 * computed in advance from every report of the site (shown offline and at once); a single one is
 * shown too, its count said under the chart.
 */
@Composable
internal fun CanyonSeasonCard(seasonality: CanyonSeasonality, today: LocalDate, modifier: Modifier = Modifier) {
    if (!seasonality.hasDescents) return
    val season = seasonality.flowSeason()
    val locale = LocalLocale.current.platformLocale

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(TestTags.DETAIL_SEASON),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.season_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            SeasonChart(profiles = seasonality.profiles, current = today.month, locale = locale)
            FlowLegend()
            season?.let {
                Text(
                    text = flowSeasonLine(it, locale),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = pluralStringResource(R.plurals.season_from_descents, seasonality.descentCount, seasonality.descentCount),
                style = MaterialTheme.typography.labelSmall,
                color = LocalDcColors.current.textMuted,
            )
        }
    }
}

/** Twelve bars, the busiest month full height, each split by the flows reported (highest on top). */
@Composable
private fun SeasonChart(profiles: List<MonthlyDebitProfile>, current: Month, locale: Locale) {
    val max = profiles.maxOf { it.reportCount }.coerceAtLeast(1)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .testTag(TestTags.DETAIL_SEASONALITY),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        profiles.forEach { profile ->
            val isCurrent = profile.month == current
            val description = monthDescription(profile, locale)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clearAndSetSemantics { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        .then(
                            if (isCurrent) {
                                Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(4.dp))
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (profile.reportCount > 0) {
                        // A month descended a few times stays visible.
                        val fraction = (profile.reportCount.toFloat() / max).coerceIn(MIN_BAR_FRACTION, 1f)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(fraction),
                        ) {
                            ORDINAL_DEBIT_LEVELS.asReversed().forEach { level ->
                                val count = profile.levelCounts[level] ?: 0
                                if (count > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(count.toFloat())
                                            .background(debitLevelColor(level)),
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = profile.month.getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun monthDescription(profile: MonthlyDebitProfile, locale: Locale): String {
    val descents = pluralStringResource(R.plurals.season_month_descents, profile.reportCount, profile.reportCount)
    val dominant = ORDINAL_DEBIT_LEVELS.maxByOrNull { profile.share(it) }?.takeIf { profile.reportCount > 0 }
    val details = when {
        dominant == null -> descents

        // "1 descent, mostly normal (100 %)" says too much of a single one.
        profile.reportCount == 1 -> "$descents, ${debitRangeWord(dominant)}"

        else ->
            "$descents, " +
                stringResource(R.string.season_mostly, debitRangeWord(dominant), (profile.share(dominant) * 100).roundToInt())
    }
    return stringResource(R.string.season_month_description, monthName(profile.month, locale), details)
}

@Composable
private fun FlowLegend() {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ORDINAL_DEBIT_LEVELS.forEach { level -> LegendDot(level) }
    }
}

@Composable
private fun LegendDot(level: NiveauDebit) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(debitLevelColor(level))
                // Black flood stays visible on a dark card.
                .border(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f), RoundedCornerShape(2.dp)),
        )
        Text(text = debitRangeWord(level), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun flowSeasonLine(season: FlowSeason, locale: Locale): String = when (season) {
    FlowSeason.AllYear -> stringResource(R.string.season_correct_all_year)

    is FlowSeason.Periods -> {
        val periods = season.periods.map { periodText(it, locale) }
        stringResource(
            R.string.season_correct,
            if (periods.size == 1) periods.single() else stringResource(R.string.season_two_periods, periods[0], periods[1]),
        )
    }

    is FlowSeason.Usual -> stringResource(R.string.season_usual_flow, debitRangeWord(season.level))
}

@Composable
private fun periodText(period: MonthPeriod, locale: Locale): String = if (period.from == period.to) {
    monthName(period.from, locale)
} else {
    stringResource(R.string.season_months, monthName(period.from, locale), monthName(period.to, locale))
}

private fun monthName(month: Month, locale: Locale): String = month.getDisplayName(TextStyle.FULL_STANDALONE, locale)

/** The shortest bar, as a share of the busiest month's. */
private const val MIN_BAR_FRACTION = 0.04f

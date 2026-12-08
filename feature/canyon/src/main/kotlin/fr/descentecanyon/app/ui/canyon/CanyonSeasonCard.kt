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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.DescentSeason
import fr.descentecanyon.app.domain.model.MonthlyDebitProfile
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.ORDINAL_DEBIT_LEVELS
import fr.descentecanyon.app.ui.components.debitLevelColor
import fr.descentecanyon.app.ui.components.debitRangeWord
import fr.descentecanyon.app.ui.components.seasonPeriodsText
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * When the canyon is descended and with what flow, opened from the Conditions tab: the descents of each month
 * as bars split by the flow reported (the month of [today] outlined), then the months it is usually
 * descended in when they are enough to tell it ([DescentSeason]). Only the canyon's own descents (the
 * reports "Parcouru", which the count under the chart says), computed in advance from every report of
 * the site (shown offline and at once); a single one is shown too.
 */
@Composable
internal fun CanyonSeasonDetails(seasonality: CanyonSeasonality, today: LocalDate, modifier: Modifier = Modifier) {
    if (!seasonality.hasDescents) return
    val season = seasonality.season()
    val locale = LocalLocale.current.platformLocale

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.season_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        SeasonChart(profiles = seasonality.profiles, current = today.month, locale = locale)
        FlowLegend()
        season?.let {
            Text(
                text = seasonLine(it, locale),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            it.usualFlow?.let { level ->
                Text(
                    text = stringResource(R.string.season_usual_flow, debitRangeWord(level)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(
            text = pluralStringResource(R.plurals.season_from_descents, seasonality.descentCount, seasonality.descentCount),
            style = MaterialTheme.typography.labelSmall,
            color = LocalDcColors.current.textMuted,
        )
    }
}

/** The bars of [CanyonSeasonDetails] in a thumbnail: the same flows by month, no text. */
@Composable
internal fun SeasonSparkbars(profiles: List<MonthlyDebitProfile>, current: Month, modifier: Modifier = Modifier) {
    val max = profiles.maxOf { it.reportCount }.coerceAtLeast(1)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        profiles.forEach { profile ->
            MonthBar(
                profile,
                max,
                isCurrent = profile.month == current,
                shape = RoundedCornerShape(1.dp),
                Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/** One month as high as its descents, split by the flows reported (highest on top). */
@Composable
private fun MonthBar(profile: MonthlyDebitProfile, max: Int, isCurrent: Boolean, shape: Shape, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .then(if (isCurrent) Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier),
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
                MonthBar(profile, max, isCurrent, RoundedCornerShape(4.dp), Modifier.weight(1f).fillMaxWidth())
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

/** "Avril à octobre, surtout mai à septembre": the season, then its busiest months when they say more. */
@Composable
internal fun seasonLine(season: DescentSeason, locale: Locale): String {
    val months = seasonPeriodsText(season.periods)
    val line = season.busiest?.let { stringResource(R.string.season_mostly_in, months, seasonPeriodsText(listOf(it))) } ?: months
    return line.replaceFirstChar { it.titlecase(locale) }
}

private fun monthName(month: Month, locale: Locale): String = month.getDisplayName(TextStyle.FULL_STANDALONE, locale)

/** The shortest bar, as a share of the busiest month's. */
private const val MIN_BAR_FRACTION = 0.04f

package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.MonthStanding
import fr.descentecanyon.app.domain.model.ORDINAL_DEBIT_LEVELS
import fr.descentecanyon.app.domain.model.SeasonSummary
import fr.descentecanyon.app.ui.components.debitRangeWord
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * When the canyon is descended, in the Conditions tab: the usual season and its busiest months, the
 * descents of each month as bars, where the month of [today] stands with the flow usually reported
 * then, and the season the topo gives. From every report of the site, computed in advance (shown
 * offline and at once); a canyon with too few descents takes its neighbours' months, said so.
 * With [showFlows], the same months can show the flows reported instead of the descents, in place.
 */
@Composable
internal fun CanyonSeasonCard(
    seasonality: CanyonSeasonality,
    topoPeriod: String?,
    today: LocalDate,
    showFlows: Boolean,
    modifier: Modifier = Modifier,
) {
    val summary = seasonality.summary() ?: return
    val locale = LocalLocale.current.platformLocale
    val colors = LocalDcColors.current
    val month = today.month
    // The flows chart needs as many reports.
    val flowProfiles = seasonality.profiles.takeIf { showFlows && seasonality.reportCount >= MIN_REPORTS_FOR_SEASONALITY }
    var flowsShown by rememberSaveable { mutableStateOf(false) }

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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.season_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = usualSeasonLine(summary, locale),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                peakLine(summary, locale)?.let { line ->
                    Text(text = line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (flowProfiles != null) {
                SeasonChartToggle(flowsShown = flowsShown, onFlowsShown = { flowsShown = it })
            }
            if (flowProfiles != null && flowsShown) {
                MonthlyFlowsChart(profiles = flowProfiles, height = 96.dp)
            } else {
                SeasonBars(summary = summary, current = month, locale = locale)
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = currentMonthLine(summary, month, locale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = when (summary.standing(month)) {
                        MonthStanding.OFF, MonthStanding.RARE -> colors.warning
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                monthFlowLine(seasonality, month, locale)?.let { line ->
                    Text(text = line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            topoPeriod?.takeIf { it.isNotBlank() }?.let { period ->
                Text(
                    text = stringResource(R.string.season_topo_period, period.trim().replace(Regex("\\s+"), " ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = when {
                    flowProfiles != null && flowsShown ->
                        pluralStringResource(R.plurals.seasonality_subtitle, seasonality.reportCount, seasonality.reportCount)

                    summary.fromNeighbours ->
                        pluralStringResource(R.plurals.season_from_neighbours, summary.neighbourCount, summary.neighbourCount)

                    else -> pluralStringResource(R.plurals.season_from_descents, summary.descentCount, summary.descentCount)
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted,
            )
        }
    }
}

/** The months as descents (the season) or as the flows reported, switched in place. */
@Composable
private fun SeasonChartToggle(flowsShown: Boolean, onFlowsShown: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().testTag(TestTags.DETAIL_SEASON_CHART)) {
        listOf(false, true).forEachIndexed { index, flows ->
            SegmentedButton(
                selected = flowsShown == flows,
                onClick = { onFlowsShown(flows) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = 2),
                modifier = Modifier.weight(1f).testTag(if (flows) TestTags.DETAIL_SEASON_FLOWS else TestTags.DETAIL_SEASON_DESCENTS),
                icon = {},
                label = {
                    Text(
                        text = stringResource(if (flows) R.string.season_chart_flows else R.string.season_chart_descents),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

/** Twelve bars, the busiest month full height; the month of today outlined. */
@Composable
private fun SeasonBars(summary: SeasonSummary, current: Month, locale: Locale) {
    val water = LocalDcColors.current.water
    val max = summary.shares.max().takeIf { it > 0.0 } ?: 1.0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Month.entries.forEach { month ->
            val share = summary.share(month)
            val description = stringResource(
                R.string.season_month_description,
                monthName(month, locale),
                (share * 100).roundToInt(),
            )
            val isCurrent = month == current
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
                    val fraction = (share / max).toFloat().coerceIn(0f, 1f)
                    if (fraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(fraction.coerceAtLeast(0.04f))
                                .background(barColor(water, summary.standing(month))),
                        )
                    }
                }
                Text(
                    text = month.getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun barColor(water: Color, standing: MonthStanding): Color = when (standing) {
    MonthStanding.PEAK -> water
    MonthStanding.USUAL -> water.copy(alpha = 0.62f)
    MonthStanding.RARE -> water.copy(alpha = 0.32f)
    MonthStanding.OFF -> water.copy(alpha = 0.18f)
}

@Composable
private fun usualSeasonLine(summary: SeasonSummary, locale: Locale): String {
    val from = summary.usualFrom
    val to = summary.usualTo
    return when {
        summary.isAllYear -> stringResource(R.string.season_all_year)
        from == null || to == null -> stringResource(R.string.season_no_usual)
        from == to -> stringResource(R.string.season_usual_one, monthName(from, locale))
        else -> stringResource(R.string.season_usual, monthName(from, locale), monthName(to, locale))
    }
}

@Composable
private fun peakLine(summary: SeasonSummary, locale: Locale): String? {
    val from = summary.peakFrom ?: return null
    val to = summary.peakTo ?: return null
    // A peak as long as the season says nothing more.
    if (summary.isAllYear && from == summary.usualFrom && to == summary.usualTo) return null
    val months = if (from == to) monthName(from, locale) else "${monthName(from, locale)} – ${monthName(to, locale)}"
    return stringResource(R.string.season_peak, months)
}

@Composable
private fun currentMonthLine(summary: SeasonSummary, month: Month, locale: Locale): String {
    val name = monthName(month, locale).replaceFirstChar { it.titlecase(locale) }
    // Rounded down: 1.6 % is under the 2 % of a month off season, "2 %" would read as on its edge.
    val percent = floor(summary.share(month) * 100).toInt()
    return when (summary.standing(month)) {
        MonthStanding.PEAK -> stringResource(R.string.season_now_peak, name)
        MonthStanding.USUAL -> stringResource(R.string.season_now_usual, name)
        MonthStanding.RARE -> stringResource(R.string.season_now_rare, name, percent)
        MonthStanding.OFF -> stringResource(R.string.season_now_off, name, percent)
    }
}

/** The flow most reported in [month], from at least [MIN_MONTH_FLOW_REPORTS] reports of the canyon itself. */
@Composable
private fun monthFlowLine(seasonality: CanyonSeasonality, month: Month, locale: Locale): String? {
    val profile = seasonality.profiles.getOrNull(month.value - 1)?.takeIf { it.reportCount >= MIN_MONTH_FLOW_REPORTS } ?: return null
    val dominant = ORDINAL_DEBIT_LEVELS.maxByOrNull { profile.share(it) } ?: return null
    return stringResource(
        R.string.season_month_flow,
        monthName(month, locale),
        debitRangeWord(dominant),
        (profile.share(dominant) * 100).roundToInt(),
        profile.reportCount,
    )
}

private fun monthName(month: Month, locale: Locale): String = month.getDisplayName(TextStyle.FULL_STANDALONE, locale)

/** Below this many reports in a month, its usual flow is not told. */
private const val MIN_MONTH_FLOW_REPORTS = 5

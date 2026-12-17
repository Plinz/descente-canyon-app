package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.isAddedInApp
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.components.reportedDayPhrase
import fr.descentecanyon.app.ui.design.DcFlowBadge
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcSpacing
import fr.descentecanyon.app.ui.design.dcFlowTextColor
import fr.descentecanyon.app.ui.test.TestTags

/** What the top of the page says of the flow: the estimate of today, then the last flow reported. */
internal data class HeroDebit(
    /** The estimates [estimate] comes from: the gauge's scale, and whether they are earlier ones. */
    val predictions: CanyonDebitPredictions?,
    val estimate: DailyDebitPrediction?,
    val report: Debit?,
    val isLoadingEstimate: Boolean,
    val isLoadingReport: Boolean,
) {
    /** Whether the block speaks of an estimate (its tap opens the conditions) or only of a report. */
    val hasEstimate: Boolean get() = estimate != null || isLoadingEstimate
}

/** Null when there is nothing to say: a forbidden canyon, or neither estimate nor report. */
internal fun heroDebit(
    detail: CanyonDetail,
    predictions: CanyonDebitPredictions?,
    isLoadingPredictions: Boolean,
    isLoadingDebits: Boolean,
): HeroDebit? {
    val canyon = detail.canyon
    if (canyon.isForbidden) return null
    val canBeEstimated = detail.isLocated && !canyon.isAddedInApp
    val estimates = predictions.takeIf { canBeEstimated }
    val debit = HeroDebit(
        predictions = estimates,
        estimate = estimates?.predictions?.firstOrNull { it.horizonDays == 0 },
        report = detail.debits.firstOrNull { it.niveau != NiveauDebit.INCONNU }.takeUnless { canyon.isAddedInApp },
        isLoadingEstimate = canBeEstimated && predictions == null && isLoadingPredictions,
        isLoadingReport = !canyon.isAddedInApp && isLoadingDebits && detail.debits.isEmpty(),
    )
    // Reports loading alone open nothing: many canyons have none, the block would come and go.
    return debit.takeIf { it.hasEstimate || it.report != null }
}

/** Under the photo: can it be done today, before the figures of the canyon. */
@Composable
internal fun HeroDebitBlock(debit: HeroDebit, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    val spacing = LocalDcSpacing.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(TestTags.DETAIL_HERO_DEBIT)
            .padding(start = spacing.lg, end = spacing.md, top = spacing.md),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(if (debit.hasEstimate) R.string.hero_debit_estimate_title else R.string.hero_debit_report_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.textMuted)
        }
        if (debit.estimate != null) {
            HeroEstimate(debit.estimate, debit.predictions)
        } else if (debit.isLoadingEstimate) {
            // The height of the value and its gauge, so that the page does not move when they come.
            val typography = MaterialTheme.typography
            Text(
                text = stringResource(R.string.prediction_loading),
                style = typography.bodyMedium.copy(lineHeight = typography.titleLarge.lineHeight),
                color = colors.textMuted,
                maxLines = 1,
            )
            Spacer(Modifier.height(GAUGE_HEIGHT))
        }
        val report = debit.report
        if (report != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                DcFlowBadge(niveau = report.niveau, label = debitLevelShortLabel(report.niveau))
                Text(text = reportedDayPhrase(report.date), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        } else if (debit.isLoadingReport) {
            Box(Modifier.height(REPORT_LINE_HEIGHT))
        }
    }
}

/** The level estimated for today, in the colour of its higher end, on the gauge of the estimate. */
@Composable
private fun HeroEstimate(estimate: DailyDebitPrediction, predictions: CanyonDebitPredictions?) {
    val color = estimate.shownColorLevel()?.let { dcFlowTextColor(it) } ?: levelColor(estimate.level)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Insights, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Text(
            text = predictionSummaryValue(estimate),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
    val score = estimate.ordinalScore
    if (estimate.ordinalLevel != null && score != null) {
        DebitOrdinalGauge(
            score = score,
            ordinalCutpoints = predictions?.ordinalCutpoints.orEmpty(),
            showLabels = false,
            modifier = Modifier.padding(end = 4.dp),
        )
    }
    if (predictions?.isFromCache == true) EarlierEstimateLine(predictions, isRefreshing = false)
}

/** The gauge without its labels. */
private val GAUGE_HEIGHT = 20.dp

/** A small flow badge. */
private val REPORT_LINE_HEIGHT = 24.dp

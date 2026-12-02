package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.NearbyCanyon
import fr.descentecanyon.app.domain.usecase.GetNearbyCanyonsUseCase
import fr.descentecanyon.app.ui.components.EstimateThenReport
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.components.relativeDayLabel
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcFlowBadge
import fr.descentecanyon.app.ui.design.DcRiskBadge
import fr.descentecanyon.app.ui.design.DcRiskLevel
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.util.Locale
import kotlin.math.roundToInt

/** Canyons around this one, nearest first, with today's flow estimate and their last known flow: a plan B at a glance. */
@Composable
internal fun NearbyCanyonsSection(
    nearby: List<NearbyCanyon>,
    onCanyonClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    estimates: Map<Int, DailyDebitPrediction> = emptyMap(),
) {
    if (nearby.isEmpty()) return
    val colors = LocalDcColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .testTag(TestTags.DETAIL_NEARBY_SECTION),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(
                text = stringResource(R.string.nearby_canyons_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = pluralStringResource(
                    R.plurals.nearby_canyons_subtitle,
                    nearby.size,
                    nearby.size,
                    GetNearbyCanyonsUseCase.DEFAULT_RADIUS_KM.roundToInt(),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(nearby, key = { it.summary.id }) { canyon ->
                NearbyCanyonCard(canyon = canyon, estimate = estimates[canyon.summary.id], onClick = { onCanyonClick(canyon.summary.id) })
            }
        }
    }
}

@Composable
private fun NearbyCanyonCard(canyon: NearbyCanyon, estimate: DailyDebitPrediction?, onClick: () -> Unit) {
    val colors = LocalDcColors.current
    val summary = canyon.summary
    val distance = formatDistanceKm(canyon.distanceKm, LocalLocale.current.platformLocale)
    val level = summary.dernierDebit
    val reportDate = summary.dernierDebitDate
    val condition = when {
        summary.isForbidden -> stringResource(R.string.nearby_forbidden)
        level != null && reportDate != null -> "${debitLevelLabel(level)}, ${relativeDayLabel(reportDate)}"
        else -> stringResource(R.string.nearby_no_recent_report)
    }
    val description = stringResource(R.string.nearby_canyon_description, summary.nom, distance, condition)
    DcCard(
        onClick = onClick,
        modifier = Modifier
            .width(184.dp)
            .semantics { contentDescription = description }
            .testTag(TestTags.detailNearbyCanyon(summary.id)),
        contentPadding = 12.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = summary.nom,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(
                    distance,
                    summary.cotation.takeIf { it.isNotBlank() },
                    summary.interet?.let { String.format(LocalLocale.current.platformLocale, "★ %.1f", it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                summary.isForbidden -> DcRiskBadge(text = stringResource(R.string.nearby_forbidden), level = DcRiskLevel.High)

                // Today's estimate first, then the report in a word (the card is narrow), its day while it fits.
                (level != null && reportDate != null) || estimate?.ordinalLevel != null -> EstimateThenReport(estimate) { withDay ->
                    if (level != null && reportDate != null) {
                        DcFlowBadge(niveau = level, label = debitLevelShortLabel(level))
                        if (withDay) {
                            Text(
                                text = relativeDayLabel(reportDate),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }

                else -> Text(
                    text = stringResource(R.string.nearby_no_recent_report),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun formatDistanceKm(distanceKm: Double, locale: Locale): String = if (distanceKm < 10.0) {
    String.format(locale, "%.1f km", distanceKm)
} else {
    String.format(locale, "%.0f km", distanceKm)
}

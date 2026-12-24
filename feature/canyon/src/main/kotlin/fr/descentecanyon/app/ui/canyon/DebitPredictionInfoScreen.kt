package fr.descentecanyon.app.ui.canyon

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.DebitLiveCheck
import fr.descentecanyon.app.domain.model.DebitPredictionDriver
import fr.descentecanyon.app.domain.model.DebitPredictionInfoSummary
import fr.descentecanyon.app.domain.model.DebitPredictionReliability
import fr.descentecanyon.app.domain.model.FlowRegulation
import fr.descentecanyon.app.domain.model.PredictionConfidence
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebitPredictionInfoScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: DebitPredictionInfoViewModel = hiltViewModel(),
) {
    val uiState = viewModel.uiState.collectAsStateWithLifecycle().value

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CompactAppBar(
                title = stringResource(R.string.prediction_info_title),
                navigation = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        when {
            uiState.isLoading -> LoadingContent(innerPadding)

            uiState.summary != null -> DebitPredictionInfoContent(
                summary = uiState.summary,
                canyonPredictions = uiState.canyonPredictions,
                modifier = Modifier.padding(innerPadding),
                contentPadding = contentPadding,
            )

            else -> ErrorContent(
                message = uiState.error?.asString() ?: stringResource(R.string.prediction_info_error),
                onBackClick = onBackClick,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}

@Composable
private fun LoadingContent(innerPadding: PaddingValues) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun ErrorContent(message: String, onBackClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = message, color = MaterialTheme.colorScheme.error)
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = onBackClick) {
            Text(text = stringResource(R.string.back))
        }
    }
}

/**
 * The plain things first: what it is, what it stands on for this canyon, how far to trust it. How it
 * is made, its daily check and its limits come below, folded, for whoever wants them.
 */
@Composable
private fun DebitPredictionInfoContent(
    summary: DebitPredictionInfoSummary,
    canyonPredictions: CanyonDebitPredictions?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val numberFormat = remember(locale) { NumberFormat.getIntegerInstance(locale) }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(TestTags.PREDICTION_INFO_LIST),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "brief") {
            InfoCard(title = stringResource(R.string.prediction_info_brief_title), highlighted = true) {
                BulletLine(stringResource(R.string.prediction_info_brief_what))
                BulletLine(stringResource(R.string.prediction_info_brief_range))
                BulletLine(stringResource(R.string.prediction_info_brief_aid))
            }
        }
        canyonPredictions?.let { predictions ->
            item(key = "basis") { PredictionBasisCard(predictions) }
        }
        item(key = "trust") {
            TrustCard(reliability = canyonPredictions?.reliability, flowRegulation = canyonPredictions?.flowRegulation)
        }

        item(key = "more") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.prediction_info_more_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                FoldedSection(title = stringResource(R.string.prediction_info_reading_title)) {
                    Paragraph(stringResource(R.string.prediction_info_reading_p1))
                    Paragraph(stringResource(R.string.prediction_info_reading_p2))
                }
                summary.liveCheck?.let { check ->
                    FoldedSection(title = stringResource(R.string.prediction_info_live_title), tag = TestTags.PREDICTION_INFO_LIVE) {
                        LiveCheckContent(check)
                    }
                }
                FoldedSection(title = stringResource(R.string.prediction_info_data_title)) {
                    Paragraph(stringResource(R.string.prediction_info_data_p1))
                    Paragraph(stringResource(R.string.prediction_info_data_p2))
                }
                FoldedSection(title = stringResource(R.string.prediction_info_influence_title)) {
                    Paragraph(stringResource(R.string.prediction_info_influence_p1))
                    summary.topDrivers.forEach { driver ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                text = stringResource(driver.titleRes),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Paragraph(stringResource(driver.descriptionRes))
                        }
                    }
                }
                FoldedSection(title = stringResource(R.string.prediction_info_limits_title)) {
                    Paragraph(stringResource(R.string.prediction_info_limits_p1))
                    Paragraph(stringResource(R.string.prediction_info_limits_p2))
                }
                FoldedSection(title = stringResource(R.string.prediction_info_training_title)) {
                    listOf(
                        stringResource(R.string.prediction_info_stat_total_observations, numberFormat.format(summary.trainRowCount)),
                        stringResource(R.string.prediction_info_stat_checked_rows, numberFormat.format(summary.testRowCount)),
                        stringResource(R.string.prediction_info_stat_feature_count, numberFormat.format(summary.featureCount)),
                        stringResource(R.string.prediction_info_stat_canyon_count, numberFormat.format(summary.canyonCount)),
                        stringResource(R.string.prediction_info_stat_massif_count, numberFormat.format(summary.massifCount)),
                        stringResource(R.string.prediction_info_stat_region_count, numberFormat.format(summary.regionCount)),
                    ).forEach { stat -> BulletLine(stat) }
                }
            }
        }
    }
}

/**
 * What each confidence was worth over the past seasons, then on this canyon when it has been checked,
 * and the dam or intake whose effect the estimate does not see.
 */
@Composable
private fun TrustCard(reliability: DebitPredictionReliability?, flowRegulation: FlowRegulation?) {
    InfoCard(title = stringResource(R.string.prediction_info_trust_title), highlighted = true) {
        Paragraph(stringResource(R.string.prediction_info_trust_intro))
        listOf(
            PredictionConfidence.HIGH to R.string.prediction_info_trust_high,
            PredictionConfidence.MEDIUM to R.string.prediction_info_trust_medium,
            PredictionConfidence.LOW to R.string.prediction_info_trust_low,
        ).forEach { (confidence, text) ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(confidenceColor(confidence)),
                )
                Text(text = stringResource(text), style = MaterialTheme.typography.bodyMedium)
            }
        }
        reliability?.let {
            Text(
                text = stringResource(R.string.prediction_reliability, it.firstYear, it.lastYear, it.shownRight, it.reportCount),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        flowRegulation?.let { FlowRegulationLine(it, modifier = Modifier.padding(top = 4.dp)) }
    }
}

/**
 * The estimates of the last days set against the flows reported for those days: how often the most
 * likely level was the one reported, or next to it, by how far ahead the estimate was made.
 */
@Composable
private fun LiveCheckContent(check: DebitLiveCheck) {
    val locale = LocalLocale.current.platformLocale
    val colors = LocalDcColors.current
    val since = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(check.since)
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
    Paragraph(stringResource(R.string.prediction_info_live_intro, check.days, since))
    val horizons = check.horizons.filter { it.reportCount > 0 }.sortedBy { it.horizonDays }
    if (horizons.isEmpty()) {
        Paragraph(stringResource(R.string.prediction_info_live_empty))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            val header = MaterialTheme.typography.labelMedium
            Text(
                stringResource(R.string.prediction_info_live_made),
                style = header,
                color = colors.textMuted,
                modifier = Modifier.weight(1.3f),
            )
            Text(
                stringResource(R.string.prediction_info_live_exact),
                style = header,
                color = colors.textMuted,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.prediction_info_live_within_one),
                style = header,
                color = colors.textMuted,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        horizons.forEach { horizon ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1.3f)) {
                    Text(
                        text = stringResource(
                            when (horizon.horizonDays) {
                                0 -> R.string.prediction_info_live_same_day
                                1 -> R.string.prediction_info_live_day_before
                                2 -> R.string.prediction_info_live_two_days_before
                                3 -> R.string.prediction_info_live_three_days_before
                                else -> R.string.prediction_info_live_four_days_before
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = pluralStringResource(R.plurals.prediction_info_live_reports, horizon.reportCount, horizon.reportCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted,
                    )
                }
                listOf(horizon.exactCount, horizon.withinOneCount).forEach { count ->
                    Text(
                        text = percent.format(count.toDouble() / horizon.reportCount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
    Text(
        text = stringResource(R.string.prediction_info_live_legend),
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
    )
    horizons.firstOrNull { it.horizonDays == 0 && it.highReportCount > 0 }?.let { sameDay ->
        Paragraph(
            pluralStringResource(
                R.plurals.prediction_info_live_high,
                sameDay.highReportCount,
                sameDay.highReportCount,
                sameDay.highCaughtCount,
            ),
        )
    }
}

@Composable
internal fun InfoCard(title: String, highlighted: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (highlighted) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/** A title that opens and closes its text: the details stay out of the way until asked for. */
@Composable
internal fun FoldedSection(
    title: String,
    tag: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().then(if (tag != null) Modifier.testTag(tag) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = stringResource(if (expanded) R.string.outing_detail_hide else R.string.outing_detail_show),
                    role = Role.Button,
                ) { expanded = !expanded }
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = LocalDcColors.current.textMuted,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun Paragraph(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium)
}

private val DebitPredictionDriver.titleRes: Int
    get() = when (this) {
        DebitPredictionDriver.CANYON_HISTORY -> R.string.prediction_driver_canyon_history_title
        DebitPredictionDriver.NEIGHBOR_REPORTS -> R.string.prediction_driver_neighbor_reports_title
        DebitPredictionDriver.RAIN_GAUGES -> R.string.prediction_driver_rain_gauges_title
        DebitPredictionDriver.RIVER_GAUGE -> R.string.prediction_driver_river_gauge_title
        DebitPredictionDriver.AREA_CONTEXT -> R.string.prediction_driver_area_context_title
        DebitPredictionDriver.RECENT_RAIN -> R.string.prediction_driver_recent_rain_title
        DebitPredictionDriver.TEMPERATURE_SNOW -> R.string.prediction_driver_temperature_snow_title
        DebitPredictionDriver.SEASON -> R.string.prediction_driver_season_title
        DebitPredictionDriver.WATERSHED -> R.string.prediction_driver_watershed_title
    }

private val DebitPredictionDriver.descriptionRes: Int
    get() = when (this) {
        DebitPredictionDriver.CANYON_HISTORY -> R.string.prediction_driver_canyon_history_description
        DebitPredictionDriver.NEIGHBOR_REPORTS -> R.string.prediction_driver_neighbor_reports_description
        DebitPredictionDriver.RAIN_GAUGES -> R.string.prediction_driver_rain_gauges_description
        DebitPredictionDriver.RIVER_GAUGE -> R.string.prediction_driver_river_gauge_description
        DebitPredictionDriver.AREA_CONTEXT -> R.string.prediction_driver_area_context_description
        DebitPredictionDriver.RECENT_RAIN -> R.string.prediction_driver_recent_rain_description
        DebitPredictionDriver.TEMPERATURE_SNOW -> R.string.prediction_driver_temperature_snow_description
        DebitPredictionDriver.SEASON -> R.string.prediction_driver_season_description
        DebitPredictionDriver.WATERSHED -> R.string.prediction_driver_watershed_description
    }

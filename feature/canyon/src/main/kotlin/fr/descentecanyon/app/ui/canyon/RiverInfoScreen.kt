package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.test.TestTags
import kotlin.math.roundToInt

/**
 * How to read the river flow of a canyon page, as "Comprendre l'estimation" does for the estimate:
 * the plain things first (what it is, how to read it, what this river is), the rest folded.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RiverInfoScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: RiverInfoViewModel = hiltViewModel(),
) {
    val river by viewModel.river.collectAsStateWithLifecycle()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CompactAppBar(
                title = stringResource(R.string.river_info_title),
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
        RiverInfoContent(river = river, contentPadding = contentPadding, modifier = Modifier.padding(innerPadding))
    }
}

@Composable
private fun RiverInfoContent(river: MeasuredRiverFlow?, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val hasBands = river?.zones?.isNotEmpty() ?: true
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(TestTags.RIVER_INFO_LIST),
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
                BulletLine(stringResource(R.string.river_info_brief_what))
                BulletLine(stringResource(if (hasBands) R.string.river_info_brief_read_levels else R.string.river_info_brief_read_flow))
                BulletLine(stringResource(R.string.river_info_brief_aid))
            }
        }
        river?.let { flow -> item(key = "basis") { RiverBasisCard(flow) } }
        item(key = "more") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.prediction_info_more_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                FoldedSection(title = stringResource(R.string.river_info_read_title), initiallyExpanded = true) {
                    ReadingContent(river, hasBands)
                }
                FoldedSection(title = stringResource(R.string.river_info_source_title)) {
                    Paragraph(stringResource(R.string.river_info_source_p1))
                    Paragraph(stringResource(R.string.river_info_source_p2))
                    // The threshold of the arrow, as the card computes it.
                    Paragraph(stringResource(R.string.river_info_source_p3, ((MeasuredRiverFlow.TREND_RATIO - 1) * 100).roundToInt()))
                }
                FoldedSection(title = stringResource(R.string.river_info_colours_title)) {
                    Paragraph(stringResource(R.string.river_info_colours_p1))
                    Paragraph(stringResource(R.string.river_info_colours_p2))
                    Paragraph(stringResource(R.string.river_info_colours_p3))
                }
                FoldedSection(title = stringResource(R.string.river_info_where_title)) {
                    Paragraph(stringResource(R.string.river_info_where_p1))
                    Paragraph(stringResource(R.string.river_info_where_p2))
                    Paragraph(stringResource(R.string.river_info_where_p3))
                }
                FoldedSection(title = stringResource(R.string.river_info_limits_title)) {
                    Paragraph(stringResource(R.string.river_info_limits_p1))
                    Paragraph(stringResource(R.string.river_info_limits_p2))
                    Paragraph(stringResource(R.string.river_info_limits_p3))
                }
            }
        }
    }
}

/** What this river is for this canyon: the station, where it is, its latest measure, the bands. */
@Composable
private fun RiverBasisCard(flow: MeasuredRiverFlow) {
    val locale = LocalLocale.current.platformLocale
    val km = flow.kmDownstream
    val away = flow.neighbourKm
    InfoCard(title = stringResource(R.string.river_info_basis_title)) {
        BulletLine(stringResource(R.string.river_info_basis_station, flow.stationName))
        BulletLine(
            when {
                flow.isNeighbour && away != null -> stringResource(R.string.river_info_basis_neighbour_km, formatKm(away, locale))
                flow.isNeighbour -> stringResource(R.string.river_info_basis_neighbour)
                flow.isUpstream -> stringResource(R.string.river_info_basis_upstream)
                km != null -> stringResource(R.string.river_info_basis_downstream_km, formatKm(km, locale))
                else -> stringResource(R.string.river_info_basis_downstream)
            },
        )
        val measuredAt = flow.measuredAt.takeIf { flow.flowM3s != null }
        BulletLine(
            if (measuredAt != null) {
                stringResource(R.string.river_info_basis_measure_now, measureTime(measuredAt, locale))
            } else {
                stringResource(R.string.river_info_basis_measure_yesterday)
            },
        )
        BulletLine(
            if (flow.zones.isNotEmpty()) {
                stringResource(R.string.river_info_basis_bands, flow.zones.size)
            } else {
                stringResource(R.string.river_info_basis_no_bands)
            },
        )
    }
}

/** The chart of this river with its numbers, then what each one marks. */
@Composable
private fun ReadingContent(river: MeasuredRiverFlow?, hasBands: Boolean) {
    val example = river?.takeIf { it.hasChart() }
    if (example != null) RiverChart(example, Modifier.fillMaxWidth(), annotated = true)
    // Numbered like the chart when it is there; without it, plain bullets.
    @Composable
    fun line(number: Int, text: String) = if (example != null) NumberedLine(number, text) else BulletLine(text)
    line(1, stringResource(R.string.river_info_read_time))
    line(2, stringResource(R.string.river_info_read_flow))
    if (hasBands) line(3, stringResource(R.string.river_info_read_bands))
    // Without bands, there is no 3: the latest measure takes its number.
    line(if (hasBands) 4 else 3, stringResource(R.string.river_info_read_dot))
    Paragraph(stringResource(R.string.river_info_read_log))
}

@Composable
private fun NumberedLine(number: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier.padding(top = 1.dp).size(18.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                color = MaterialTheme.colorScheme.onPrimary,
                // Trimmed so the digit sits in the middle of the circle.
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

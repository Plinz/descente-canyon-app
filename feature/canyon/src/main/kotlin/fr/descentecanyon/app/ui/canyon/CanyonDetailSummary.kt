package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonPhoto
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.Regulation
import fr.descentecanyon.app.ui.components.CotationBadge
import fr.descentecanyon.app.ui.components.CotationGuideDialog
import fr.descentecanyon.app.ui.components.ForbiddenBadge
import fr.descentecanyon.app.ui.components.InterestStars
import fr.descentecanyon.app.ui.components.canyonDurationText
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcMetricTile
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.LocalDcSpacing
import fr.descentecanyon.app.ui.design.LocalDcTypography
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags
import java.util.Locale
import kotlin.math.ceil

@Composable
internal fun SummaryCard(
    detail: CanyonDetail,
    onPersistedPhotoMissing: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onShowMap: (() -> Unit)? = null,
    heroPhoto: CanyonPhoto? = detail.photos.firstOrNull(),
    /** Right under the photo: seen on opening the page, whatever the tab. */
    vigilanceBanner: (@Composable () -> Unit)? = null,
    heroDebit: HeroDebit? = null,
    onOpenDebit: () -> Unit = {},
    onShowRegulations: () -> Unit = {},
) {
    val canyon = detail.canyon
    val colors = LocalDcColors.current
    val shapes = LocalDcShapes.current
    val spacing = LocalDcSpacing.current
    var showCotationGuide by rememberSaveable { mutableStateOf(false) }
    if (showCotationGuide) CotationGuideDialog(cotation = canyon.cotation, onDismiss = { showCotationGuide = false })

    DcCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
        variant = DcCardVariant.Elevated,
        contentPadding = 0.dp,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
            ) {
                if (heroPhoto != null) {
                    HeroPhoto(
                        photo = heroPhoto,
                        onPersistedPhotoMissing = onPersistedPhotoMissing,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(colors.waterDeep, colors.backgroundElevated, colors.rock.copy(alpha = 0.72f)),
                                ),
                            ),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, colors.surfacePhotoScrim),
                                startY = 40f,
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (canyon.isForbidden) {
                            ForbiddenBadge(onPhoto = true)
                        } else {
                            CotationBadge(
                                cotation = canyon.cotation,
                                onPhoto = true,
                                onClick = { showCotationGuide = true }.takeIf { canyon.cotation.isNotBlank() },
                                modifier = Modifier.testTag(TestTags.COTATION_BADGE),
                            )
                        }
                        canyon.interet?.let { interest ->
                            // Over the photo scrim: light text, readable on any picture.
                            InterestStars(interest = interest, textColor = colors.snow, emptyStarColor = colors.snow.copy(alpha = 0.6f))
                        }
                    }
                    Text(
                        text = canyon.nom,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.snow,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = colors.waterMist,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${canyon.commune} - ${canyon.pays}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.waterMist,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                onShowMap?.let { onClick ->
                    // Where the floating map button would cover the first cards at the top of the page.
                    DcHint(
                        hint = Hint.CANYON_MAP,
                        title = stringResource(R.string.show_map_points),
                        text = stringResource(R.string.hint_canyon_map_body),
                        modifier = Modifier.align(Alignment.TopStart).padding(spacing.md),
                    ) {
                        Surface(
                            onClick = onClick,
                            modifier = Modifier.testTag(TestTags.DETAIL_HERO_MAP),
                            shape = shapes.pill,
                            color = colors.surfacePhotoScrim.copy(alpha = 0.72f),
                            contentColor = colors.snow,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.show_map_points), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                heroPhoto?.auteur?.takeIf { it.isNotBlank() }?.let { author ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(spacing.md),
                        shape = shapes.pill,
                        color = colors.surfacePhotoScrim.copy(alpha = 0.72f),
                        contentColor = colors.snow,
                    ) {
                        Text(
                            text = author,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xs),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            vigilanceBanner?.invoke()
            heroDebit?.let { HeroDebitBlock(debit = it, onClick = onOpenDebit) }
            val regulationsInForce = detail.regulations.filter { it.isInForce }
            if (regulationsInForce.isNotEmpty()) {
                RegulationsInForce(
                    regulations = regulationsInForce,
                    onClick = onShowRegulations,
                    modifier = Modifier.padding(start = spacing.lg, end = spacing.md, top = spacing.xs),
                )
            }
            SummaryStatsGrid(
                detail = detail,
                // The line of the texts is as tall as a touch target: it leaves its own room below.
                modifier = Modifier.padding(
                    start = spacing.lg,
                    end = spacing.lg,
                    top = if (regulationsInForce.isEmpty()) spacing.lg else 0.dp,
                    bottom = spacing.lg,
                ),
            )
        }
    }
}

/** The texts in force in one line, before the figures: their detail is at the end of the topo. */
@Composable
private fun RegulationsInForce(regulations: List<Regulation>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tint = if (regulations.any { it.forbids }) MaterialTheme.colorScheme.error else LocalDcColors.current.warning
    // "Arrêtés" only when they all are: the site also files conventions and notes among its texts.
    val summary = if (regulations.all { it.title.startsWith("Arrêté", ignoreCase = true) }) {
        R.plurals.regulations_in_force_orders
    } else {
        R.plurals.regulations_in_force_texts
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .testTag(TestTags.DETAIL_REGULATIONS_LINE),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Gavel, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(
            text = pluralStringResource(summary, regulations.size, regulations.size),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = tint)
    }
}

@Composable
private fun SummaryStatsGrid(detail: CanyonDetail, modifier: Modifier = Modifier) {
    val canyon = detail.canyon

    // In pairs, each in the same place from one canyon to the next: a row when one of its two is known.
    val parcoursRows = listOf(
        listOf(
            SummaryStat(stringResource(R.string.altitude), canyon.altitudeDepart?.let { "${it}\u00A0m" }),
            SummaryStat(stringResource(R.string.elevation), canyon.denivele?.let { "${it}\u00A0m" }),
        ),
        listOf(
            SummaryStat(stringResource(R.string.length), canyon.longueur?.let { "${it}\u00A0m" }),
            SummaryStat(stringResource(R.string.max_waterfall), canyon.cascadeMax?.let { "${it}\u00A0m" }),
        ),
        listOf(
            SummaryStat(stringResource(R.string.rope), canyon.cordeMin?.let { "${it}\u00A0m" }),
            SummaryStat(stringResource(R.string.watershed_area), detail.watershed?.areaKm2?.let(::formatAreaKm2)),
        ),
    ).filter { row -> row.any { !it.value.isNullOrBlank() } }

    val timeStats = listOf(
        SummaryStat(stringResource(R.string.approach), canyonDurationText(canyon.tempsApproche)),
        SummaryStat(stringResource(R.string.descent), canyonDurationText(canyon.tempsDescente)),
        SummaryStat(stringResource(R.string.return_path), canyonDurationText(canyon.tempsRetour)),
    ).filter { !it.value.isNullOrBlank() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (parcoursRows.isNotEmpty()) {
            SummaryMetricSection(
                title = stringResource(R.string.canyon_summary_parcours),
                rows = parcoursRows,
            )
        }
        if (timeStats.isNotEmpty()) {
            SummaryTimesSection(
                title = stringResource(R.string.canyon_summary_timing),
                stats = timeStats,
            )
        }
    }
}

/**
 * Where the canyon is, at the top of the topo: like the cards below it (title, then text), the
 * places two by two, each its small label over its value, so that a long name wraps in its column.
 */
@Composable
internal fun LocationCard(detail: CanyonDetail, modifier: Modifier = Modifier) {
    val canyon = detail.canyon
    val locationStats = listOf(
        SummaryStat(
            stringResource(R.string.communes),
            locationCommunes(canyon.communes, canyon.departement, canyon.region).takeIf { it.isNotEmpty() }?.joinToString(),
        ),
        SummaryStat(stringResource(R.string.department), canyon.departement?.let(::listedPlaces)?.joinToString()),
        SummaryStat(stringResource(R.string.region), canyon.region),
        SummaryStat(stringResource(R.string.massif), canyon.massif),
        SummaryStat(stringResource(R.string.watercourse), canyon.coursEau),
        SummaryStat(stringResource(R.string.basin), canyon.bassin),
    ).filter { !it.value.isNullOrBlank() }
    if (locationStats.isEmpty()) return
    val colors = LocalDcColors.current

    DcCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = 12.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.location),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            locationStats.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { stat ->
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stat.label.uppercase(),
                                style = LocalDcTypography.current.metricLabel,
                                color = colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stat.value.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                            )
                        }
                    }
                    // A lone last place keeps the width of a column.
                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * The communes of the sheet without the subdivisions and region the site lists among them
 * ("Isère, Savoie, Saint-Béron" for a canyon in Isère and Savoie): they have their own line.
 */
internal fun locationCommunes(communes: List<String>, subdivision: String?, region: String?): List<String> {
    val above = listOfNotNull(subdivision, region).flatMap(::listedPlaces).map { it.lowercase() }.toSet()
    return communes.map { it.trim() }.filter { it.isNotEmpty() && it.lowercase() !in above }.distinct()
}

/** "Isère , Savoie" as the site writes several places in one field: each place, trimmed. */
private fun listedPlaces(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

private data class SummaryStat(val label: String, val value: String?)

internal fun formatAreaKm2(areaKm2: Double): String {
    val precision = if (areaKm2 >= 100.0) {
        "%.0f"
    } else if (areaKm2 >= 10.0) {
        "%.1f"
    } else {
        "%.2f"
    }
    return String.format(Locale.getDefault(), "$precision km²", areaKm2)
}

@Composable
private fun SummaryMetricSection(title: String, rows: List<List<SummaryStat>>, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricSectionTitle(title)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { rowStats ->
                // The tiles of a row as tall as each other, a label on two lines or not.
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowStats.forEach { stat ->
                        DcMetricTile(
                            label = stat.label,
                            value = stat.value?.takeIf { it.isNotBlank() } ?: "–",
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

/** The times of the outing in one tile, in the order of the day: approach › descent › return. */
@Composable
private fun SummaryTimesSection(title: String, stats: List<SummaryStat>, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricSectionTitle(title)
        DcCard(modifier = Modifier.fillMaxWidth(), variant = DcCardVariant.Condition, contentPadding = 12.dp) {
            StepsRow(stats)
        }
    }
}

@Composable
private fun MetricSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = LocalDcColors.current.textSecondary,
    )
}

/**
 * The [steps] side by side, a chevron between two, in columns sharing the width as evenly as their
 * texts allow; short of room, the longest values wrap between their words. The values on fewer lines
 * and the chevrons are centered on the lines of the tallest value, and each chevron sits halfway
 * between the two values it links. When even the longest words do not fit (a narrow screen, long
 * labels), one step a line: its label, and its value at the end.
 */
@Composable
private fun StepsRow(steps: List<SummaryStat>) {
    val colors = LocalDcColors.current
    val typography = LocalDcTypography.current
    val valueTexts = steps.map { it.value ?: "-" }
    // A wrapped value is often narrower than the width it was given: where its lines end places the chevrons.
    val textMeasurer = rememberTextMeasurer()
    Layout(
        content = {
            steps.forEachIndexed { index, stat ->
                Text(text = stat.label.uppercase(), style = typography.metricLabel, color = colors.textMuted, maxLines = 1)
                Text(text = valueTexts[index], style = typography.metricValue, color = colors.textPrimary, textAlign = TextAlign.Center)
                if (index < steps.lastIndex) {
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                }
            }
        },
    ) { measurables, constraints ->
        val labels = measurables.filterIndexed { index, _ -> index % 3 == 0 }
        val values = measurables.filterIndexed { index, _ -> index % 3 == 1 }
        val chevrons = measurables.filterIndexed { index, _ -> index % 3 == 2 }.map { it.measure(Constraints()) }
        val gap = STEP_GAP.roundToPx()
        val chevronSpace = chevrons.firstOrNull()?.let { it.width + 2 * gap } ?: 0
        val room = (constraints.maxWidth - chevronSpace * chevrons.size).coerceAtLeast(0)
        val labelWidths = labels.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val preferred = values.mapIndexed { index, value -> maxOf(labelWidths[index], value.maxIntrinsicWidth(Constraints.Infinity)) }
        val least = values.mapIndexed { index, value -> maxOf(labelWidths[index], value.minIntrinsicWidth(Constraints.Infinity)) }
        if (least.sum() > room) return@Layout stepsOneALine(labels, values, constraints.maxWidth, gap)

        // Each value wrapped in its share of the room, then the columns fitted to the lines it took.
        val wrapWidths = if (preferred.sum() <= room) {
            preferred
        } else {
            val extra = room - least.sum()
            val wanted = preferred.sum() - least.sum()
            least.zip(preferred) { low, high -> low + (high - low) * extra / wanted }
        }
        val valuePlaceables = values.zip(wrapWidths) { value, width -> value.measure(Constraints(maxWidth = width)) }
        val lineWidths = valueTexts.zip(wrapWidths) { text, width ->
            textMeasurer.measure(text, typography.metricValue, constraints = Constraints(maxWidth = width)).widestLineWidth()
        }
        val columns = evened(labelWidths.zip(lineWidths, ::maxOf), room)
        val labelPlaceables = labels.zip(columns) { label, width -> label.measure(Constraints(maxWidth = width)) }
        val labelHeight = labelPlaceables.maxOf { it.height }
        val valuesHeight = valuePlaceables.maxOf { it.height }
        layout(constraints.maxWidth, labelHeight + valuesHeight) {
            var columnStart = (room - columns.sum()) / 2
            var previousValueEnd = 0
            columns.forEachIndexed { index, width ->
                val center = columnStart + width / 2
                val valueStart = center - lineWidths[index] / 2
                labelPlaceables[index].let { it.placeRelative(center - it.width / 2, 0) }
                valuePlaceables[index].let { it.placeRelative(center - it.width / 2, labelHeight + (valuesHeight - it.height) / 2) }
                chevrons.getOrNull(index - 1)?.let { chevron ->
                    val between = (previousValueEnd + valueStart) / 2
                    chevron.placeRelative(between - chevron.width / 2, labelHeight + (valuesHeight - chevron.height) / 2)
                }
                previousValueEnd = valueStart + lineWidths[index]
                columnStart += width + chevronSpace
            }
        }
    }
}

/** One step a line: its label at the start, its value at the end. */
private fun MeasureScope.stepsOneALine(labels: List<Measurable>, values: List<Measurable>, width: Int, gap: Int): MeasureResult {
    val labelPlaceables = labels.map { it.measure(Constraints(maxWidth = width)) }
    val valuePlaceables = values.mapIndexed { index, value ->
        value.measure(Constraints(maxWidth = (width - labelPlaceables[index].width - 2 * gap).coerceAtLeast(0)))
    }
    val heights = labelPlaceables.zip(valuePlaceables) { label, value -> maxOf(label.height, value.height) }
    val lineGap = STEP_LINE_GAP.roundToPx()
    return layout(width, heights.sum() + lineGap * (heights.size - 1)) {
        var y = 0
        heights.forEachIndexed { index, height ->
            labelPlaceables[index].let { it.placeRelative(0, y + (height - it.height) / 2) }
            valuePlaceables[index].let { it.placeRelative(width - it.width, y + (height - it.height) / 2) }
            y += height + lineGap
        }
    }
}

/** The width of the longest line, whatever the width the text was laid out in. */
private fun TextLayoutResult.widestLineWidth(): Int = (0 until lineCount).maxOf { ceil(getLineRight(it) - getLineLeft(it)).toInt() }

/** [widths] grown to share [room] as evenly as they can: the narrow ones widened first, none narrowed. */
private fun evened(widths: List<Int>, room: Int): List<Int> {
    val widest = widths.sortedDescending()
    var taken = 0
    widest.forEachIndexed { index, width ->
        val level = (room - taken) / (widest.size - index)
        if (width <= level) return widths.map { maxOf(it, level) }
        taken += width
    }
    return widths
}

private val STEP_GAP = 4.dp
private val STEP_LINE_GAP = 4.dp

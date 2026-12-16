package fr.descentecanyon.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StarHalf
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcDarkColors
import fr.descentecanyon.app.ui.design.DcFlowBadge
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.LocalDcSpacing
import fr.descentecanyon.app.ui.design.dcFlowTextColor
import fr.descentecanyon.app.ui.design.gradeColor
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate
import java.util.Locale

enum class CanyonSummaryCardVariant { Compact, Rich, MapSheet }

/** Short information at the end of the place line: the drive from a stay, the distance from the user. */
data class CanyonCardInfo(val icon: ImageVector, val text: String, val description: String)

/**
 * A canyon in a list, always three lines whatever it carries: its name and rating, where it is (and
 * [info] at the end), its interest and its badges at the end. A badge never adds a line: when they do
 * not fit, they lose their words first.
 */
@Composable
fun CanyonSummaryCard(
    canyon: CanyonSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: CanyonSummaryCardVariant = CanyonSummaryCardVariant.Compact,
    isFavorite: Boolean = false,
    onFavoriteClick: (() -> Unit)? = null,
    /** Already in the user's logbook. */
    isDescended: Boolean = false,
    info: CanyonCardInfo? = null,
    /** The other day of a stay the canyon is planned for: the first of the badges. */
    plannedOn: LocalDate? = null,
    /** The flow estimate of the day the list is about (today, or the day of the stay). */
    estimate: DailyDebitPrediction? = null,
) {
    val colors = LocalDcColors.current
    val spacing = LocalDcSpacing.current
    // No estimate on a forbidden canyon: a flow word there would read as an invitation.
    val shownEstimate = estimate.takeUnless { canyon.isForbidden }
    DcCard(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag(TestTags.canyonCard(canyon.id)),
        variant = if (variant == CanyonSummaryCardVariant.Compact) DcCardVariant.Surface else DcCardVariant.Elevated,
        contentPadding = 0.dp,
    ) {
        if (variant == CanyonSummaryCardVariant.MapSheet && onFavoriteClick != null) {
            MapSheetFavoriteContent(
                canyon = canyon,
                isFavorite = isFavorite,
                onFavoriteClick = onFavoriteClick,
                isDescended = isDescended,
                estimate = shownEstimate,
            )
            return@DcCard
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // A forbidden canyon is there for the record: it steps back.
                .alpha(if (canyon.isForbidden) FORBIDDEN_ALPHA else 1f)
                .padding(
                    start = spacing.lg,
                    top = if (variant == CanyonSummaryCardVariant.Compact) spacing.md else spacing.lg,
                    end = spacing.lg,
                    bottom = spacing.md,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = canyon.nom,
                    style = if (variant == CanyonSummaryCardVariant.MapSheet) {
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.textPrimary,
                    maxLines = if (variant == CanyonSummaryCardVariant.Compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(spacing.sm))
                if (canyon.isForbidden) ForbiddenBadge() else CotationBadge(cotation = canyon.cotation)
            }
            Row(modifier = Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = colors.textMuted,
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = canyonLocation(canyon),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                info?.let { InfoLabel(it) }
            }
            val hasBadges = plannedOn != null || shownEstimate?.ordinalLevel != null || canyon.dernierDebit != null || isDescended
            if (canyon.interet != null || hasBadges || onFavoriteClick != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    canyon.interet?.let { InterestStars(interest = it, showScale = false) }
                    Spacer(modifier = Modifier.weight(1f).widthIn(min = spacing.sm))
                    if (hasBadges) {
                        CardBadges(canyon = canyon, plannedOn = plannedOn, isDescended = isDescended, estimate = shownEstimate)
                    }
                    onFavoriteClick?.let { FavoriteButton(isFavorite = isFavorite, onClick = it, size = 36.dp) }
                }
            }
        }
    }
}

/** "France - Alpes-Maritimes". */
private fun canyonLocation(canyon: CanyonSummary): String = buildString {
    append(canyon.pays)
    canyon.departement?.let { append(" - $it") }
}

@Composable
private fun InfoLabel(info: CanyonCardInfo) {
    val colors = LocalDcColors.current
    Row(
        modifier = Modifier.padding(start = 8.dp).semantics(mergeDescendants = true) { contentDescription = info.description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = info.icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.textSecondary)
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = info.text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.textSecondary,
            maxLines = 1,
        )
    }
}

/**
 * The badges at the end of the interest line, what helps to decide first: planned another day of
 * the stay, the flow estimate, the last flow reported, then descended. Too wide, "Fait" keeps only
 * its check, the report its level, then the estimate its most likely level, then its mark alone.
 */
@Composable
private fun CardBadges(canyon: CanyonSummary, plannedOn: LocalDate?, isDescended: Boolean, estimate: DailyDebitPrediction?) {
    val level = canyon.dernierDebit
    val levelWord = level?.let { capitalized(debitRangeWord(it)) }
    val reportDay = canyon.dernierDebitDate?.let { shortRelativeDayLabel(it) }

    @Composable
    fun Badges(withDate: Boolean, fullDescended: Boolean, estimateText: EstimateText) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            plannedOn?.let { PlannedBadge(it) }
            estimate?.let { EstimateBadge(it, estimateText) }
            if (level != null && levelWord != null) {
                DcFlowBadge(niveau = level, label = if (withDate && reportDay != null) "$levelWord · $reportDay" else levelWord)
            }
            if (isDescended) DescendedBadge(compact = !fullDescended)
        }
    }
    FirstThatFits(
        { Badges(withDate = true, fullDescended = true, estimateText = EstimateText.Shown) },
        { Badges(withDate = true, fullDescended = false, estimateText = EstimateText.Shown) },
        { Badges(withDate = false, fullDescended = false, estimateText = EstimateText.Shown) },
        { Badges(withDate = false, fullDescended = false, estimateText = EstimateText.Level) },
        { Badges(withDate = false, fullDescended = false, estimateText = EstimateText.None) },
    )
}

private enum class EstimateText { Shown, Level, None }

/**
 * The flow estimate of the day, then the last report as [report] draws it (with its day or not), on
 * one line of a small card: too wide, the report loses its day, then the estimate keeps only its
 * level, then its mark, as on the cards of a list, rather than wrapping.
 */
@Composable
fun EstimateThenReport(estimate: DailyDebitPrediction?, modifier: Modifier = Modifier, report: @Composable (withDay: Boolean) -> Unit) {
    @Composable
    fun Line(estimateText: EstimateText, withDay: Boolean) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            estimate?.let { EstimateBadge(it, estimateText) }
            Row(verticalAlignment = Alignment.CenterVertically) { report(withDay) }
        }
    }
    FirstThatFits(
        { Line(EstimateText.Shown, withDay = true) },
        { Line(EstimateText.Shown, withDay = false) },
        { Line(EstimateText.Level, withDay = false) },
        { Line(EstimateText.None, withDay = false) },
        modifier = modifier,
    )
}

/**
 * The flow estimate of the day: what the canyon page shows (the level, or the range when the model
 * hesitates, in the colour of its higher end) after a chart mark, only outlined where a reported
 * flow is solid so that the two are not mixed up.
 * A flood takes the colour of the text: black on black, the dark theme would not show it.
 */
@Composable
private fun EstimateBadge(estimate: DailyDebitPrediction, text: EstimateText) {
    val level = estimate.ordinalLevel ?: return
    // A range takes the colour of its higher end, as on the canyon page.
    val colorLevel = estimate.shownColorLevel() ?: level
    val color = dcFlowTextColor(colorLevel)
    val shown = estimate.likelyRange()?.let { debitRangeLabel(it) } ?: debitLevelShortLabel(level)
    val description = stringResource(R.string.outing_conditions_estimate, shown)
    Surface(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        shape = LocalDcShapes.current.pill,
        color = Color.Transparent,
        contentColor = color,
        border = BorderStroke(1.5.dp, color),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Default.Insights, contentDescription = null, modifier = Modifier.size(13.dp))
            val label = when (text) {
                EstimateText.Shown -> shown
                EstimateText.Level -> debitLevelShortLabel(level)
                EstimateText.None -> null
            }
            label?.let { Text(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1) }
        }
    }
}

/** "jeu. 30 oct.": the other day of the stay the canyon is planned for. */
@Composable
private fun PlannedBadge(date: LocalDate) {
    val colors = LocalDcColors.current
    val day = shortDayLabel(date)
    val description = stringResource(R.string.stay_picker_planned, day)
    Surface(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        shape = LocalDcShapes.current.pill,
        color = colors.warning.copy(alpha = 0.14f),
        contentColor = colors.warning,
        border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Default.EventAvailable, contentDescription = null, modifier = Modifier.size(13.dp))
            Text(day, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/**
 * The first of [variants] whose width fits, else the last one: a line of badges shortens instead of
 * wrapping and making the card taller.
 */
@Composable
private fun FirstThatFits(vararg variants: @Composable () -> Unit, modifier: Modifier = Modifier) {
    SubcomposeLayout(modifier) { constraints ->
        val free = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
        var chosen: Placeable? = null
        for ((index, variant) in variants.withIndex()) {
            val isLast = index == variants.lastIndex
            val placeable = subcompose(index, variant).first().measure(if (isLast) constraints.copy(minWidth = 0) else free)
            if (isLast || placeable.width <= constraints.maxWidth) {
                chosen = placeable
                break
            }
        }
        val placeable = requireNotNull(chosen)
        val width = placeable.width.coerceAtMost(constraints.maxWidth)
        layout(width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

@Composable
private fun FavoriteButton(isFavorite: Boolean, onClick: () -> Unit, size: Dp) {
    IconButton(onClick = onClick, modifier = Modifier.size(size)) {
        Icon(
            imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            modifier = Modifier.size(22.dp),
            contentDescription = stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite),
            tint = if (isFavorite) MaterialTheme.colorScheme.error else LocalDcColors.current.textSecondary,
        )
    }
}

private const val FORBIDDEN_ALPHA = 0.6f

@Composable
private fun MapSheetFavoriteContent(
    canyon: CanyonSummary,
    isFavorite: Boolean,
    onFavoriteClick: () -> Unit,
    isDescended: Boolean,
    estimate: DailyDebitPrediction?,
) {
    val colors = LocalDcColors.current
    val spacing = LocalDcSpacing.current
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = spacing.lg,
                    top = spacing.lg,
                    end = spacing.lg + 96.dp,
                ),
        ) {
            Text(
                text = canyon.nom,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val location = buildString {
                append(canyon.pays)
                canyon.departement?.let { append(" - $it") }
            }
            Row(
                modifier = Modifier.padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = colors.textMuted,
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                canyon.interet?.let { interest ->
                    InterestStars(interest = interest)
                }
                EstimateThenReport(estimate = estimate, modifier = Modifier.padding(start = 8.dp)) { withDay ->
                    canyon.dernierDebit?.let { niveau ->
                        if (withDay) LastReportDate(canyon)
                        DebitBadge(niveau = niveau)
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .matchParentSize()
                .padding(top = spacing.lg, end = spacing.lg),
            horizontalAlignment = Alignment.End,
        ) {
            if (canyon.isForbidden) {
                ForbiddenBadge()
            } else {
                CotationBadge(cotation = canyon.cotation)
            }
            if (isDescended) DescendedBadge(modifier = Modifier.padding(top = 4.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                IconButton(
                    onClick = onFavoriteClick,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        modifier = Modifier.size(28.dp),
                        contentDescription = stringResource(
                            if (isFavorite) R.string.remove_favorite else R.string.add_favorite,
                        ),
                        tint = if (isFavorite) MaterialTheme.colorScheme.error else colors.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryIconBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = LocalDcShapes.current.pill,
        colors = CardDefaults.cardColors(containerColor = LocalDcColors.current.water.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, LocalDcColors.current.water.copy(alpha = 0.36f)),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier
                .padding(horizontal = 7.dp, vertical = 4.dp)
                .size(16.dp),
            tint = LocalDcColors.current.water,
        )
    }
}

/**
 * The cotation: a square tag, unlike the flow pills, with the colour of its verticality in a block
 * at its start and its text in the neutral colour, readable whatever the level. With [onClick], it
 * opens its explanation and shows an info mark. [onPhoto] draws it over a picture: light text on a
 * dark tag, with the colours of the dark theme.
 */
@Composable
fun CotationBadge(
    cotation: String,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    onPhoto: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalDcColors.current
    val scale = if (onPhoto) DcDarkColors else colors
    val block = scale.gradeColor(cotation) ?: scale.textMuted
    val textColor = if (onPhoto) Color.White else colors.textPrimary
    val textStyle = if (large) {
        MaterialTheme.typography.titleLarge
    } else {
        MaterialTheme.typography.labelLarge
    }
    val content: @Composable () -> Unit = {
        Row(modifier = Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(block))
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(text = cotation, style = textStyle, fontWeight = FontWeight.Bold, color = textColor)
                if (onClick != null) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = textColor, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
    val shape = RoundedCornerShape(6.dp)
    val background = if (onPhoto) Color.Black.copy(alpha = 0.6f) else Color.Transparent
    val border = BorderStroke(1.dp, if (onPhoto) Color.White.copy(alpha = 0.6f) else colors.textMuted.copy(alpha = 0.55f))
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = shape, color = background, border = border, content = content)
    } else {
        Surface(modifier = modifier, shape = shape, color = background, border = border, content = content)
    }
}

@Composable
fun ForbiddenBadge(modifier: Modifier = Modifier, large: Boolean = false, onPhoto: Boolean = false) {
    val textStyle = if (large) {
        MaterialTheme.typography.titleLarge
    } else {
        MaterialTheme.typography.labelLarge
    }
    SummaryBadge(
        text = stringResource(R.string.canyon_badge_forbidden),
        color = MaterialTheme.colorScheme.error,
        textStyle = textStyle,
        modifier = modifier,
        onPhoto = onPhoto,
    )
}

@Composable
private fun SummaryBadge(text: String, color: Color, textStyle: TextStyle, modifier: Modifier = Modifier, onPhoto: Boolean = false) {
    // A tinted pill disappears on a dark or busy photo: there the text is light on a dark pill.
    Card(
        modifier = modifier,
        shape = LocalDcShapes.current.pill,
        colors = CardDefaults.cardColors(containerColor = if (onPhoto) Color.Black.copy(alpha = 0.6f) else color.copy(alpha = 0.12f)),
        border = if (onPhoto) BorderStroke(2.dp, color) else BorderStroke(1.dp, color.copy(alpha = 0.34f)),
    ) {
        Text(
            text = text,
            style = textStyle,
            fontWeight = FontWeight.Bold,
            color = if (onPhoto) Color.White else color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun InterestStars(
    interest: Float,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    emptyStarColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
    /** "2.5/4" rather than "2.5": the stars already show the scale where room is short. */
    showScale: Boolean = true,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        val clampedInterest = interest.coerceIn(0f, 4f)
        val fullStars = clampedInterest.toInt()
        val hasHalf = (clampedInterest - fullStars) >= 0.5f
        val emptyStars = 4 - fullStars - if (hasHalf) 1 else 0
        repeat(fullStars) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.secondary,
            )
        }
        if (hasHalf) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.StarHalf,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.secondary,
            )
        }
        repeat(emptyStars) {
            Icon(
                imageVector = Icons.Default.StarBorder,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = emptyStarColor,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            // The decimal separator of the language ("2,5" in French), as in the other lists.
            text = String.format(LocalLocale.current.platformLocale, if (showScale) "%.1f/4" else "%.1f", clampedInterest),
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun DebitBadge(niveau: NiveauDebit, modifier: Modifier = Modifier) {
    DcFlowBadge(
        niveau = niveau,
        label = debitLevelLabel(niveau),
        modifier = modifier,
    )
}

@Composable
private fun LastReportDate(canyon: CanyonSummary) {
    val date = canyon.dernierDebitDate ?: return
    Text(
        text = relativeDayLabel(date),
        style = MaterialTheme.typography.labelSmall,
        color = LocalDcColors.current.textMuted,
        modifier = Modifier.padding(end = 6.dp),
    )
}

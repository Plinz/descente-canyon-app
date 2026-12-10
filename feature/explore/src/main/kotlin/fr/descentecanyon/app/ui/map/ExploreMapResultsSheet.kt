package fr.descentecanyon.app.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.ui.design.DcEmptyState
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcSpacing

private const val MAP_RESULTS_SHEET_COMPACT_ITEM_LIMIT = 2

@Composable
internal fun MapResultsSheet(
    isLoading: Boolean,
    visibleCanyons: List<CanyonSummary>,
    estimates: Map<Int, DailyDebitPrediction>,
    listState: LazyListState,
    isExpanded: Boolean,
    hasActiveFilters: Boolean,
    bottomContentPadding: Dp,
    onClearFilters: () -> Unit,
    onCanyonClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDcColors.current
    val spacing = LocalDcSpacing.current
    val hasCompactContent = !isLoading &&
        visibleCanyons.size in 1..MAP_RESULTS_SHEET_COMPACT_ITEM_LIMIT
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (hasCompactContent) Modifier else Modifier.fillMaxHeight(0.82f),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .width(40.dp)
                    .height(4.dp),
                shape = RoundedCornerShape(2.dp),
                color = colors.borderSubtle,
            ) {}
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.lg, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.map_visible_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Icon(
                imageVector = Icons.Default.Explore,
                contentDescription = null,
                tint = colors.primaryAction,
            )
        }

        val contentAlpha = if (isExpanded) 1f else 0f
        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .alpha(contentAlpha),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            visibleCanyons.isEmpty() -> {
                EmptyVisibleCard(
                    hasActiveFilters = hasActiveFilters,
                    onClearFilters = onClearFilters,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .alpha(contentAlpha)
                        .padding(horizontal = spacing.lg, vertical = spacing.md),
                )
            }

            hasCompactContent -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(contentAlpha)
                        .padding(
                            start = spacing.lg,
                            top = spacing.sm,
                            end = spacing.lg,
                            bottom = 24.dp + bottomContentPadding,
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    visibleCanyons.forEach { canyon ->
                        NearbyCanyonCard(
                            canyon = canyon,
                            onClick = { onCanyonClick(canyon.id) },
                            estimate = estimates[canyon.id],
                        )
                    }
                }
            }

            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .alpha(contentAlpha),
                    contentPadding = PaddingValues(
                        start = spacing.lg,
                        top = spacing.sm,
                        end = spacing.lg,
                        bottom = 24.dp + bottomContentPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        items = visibleCanyons,
                        key = { canyon -> canyon.id },
                    ) { canyon ->
                        NearbyCanyonCard(
                            canyon = canyon,
                            onClick = { onCanyonClick(canyon.id) },
                            estimate = estimates[canyon.id],
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyVisibleCard(hasActiveFilters: Boolean, onClearFilters: () -> Unit, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DcEmptyState(
            title = stringResource(R.string.map_visible_empty_title),
            body = stringResource(R.string.map_visible_empty_description),
            icon = Icons.Default.Explore,
            modifier = modifier,
        )
        if (hasActiveFilters) {
            TextButton(onClick = onClearFilters) {
                Text(stringResource(R.string.search_clear_filters))
            }
        }
    }
}

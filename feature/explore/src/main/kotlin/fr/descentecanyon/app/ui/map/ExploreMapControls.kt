package fr.descentecanyon.app.ui.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.excludeFromBackGesture

/** Over the top of the map: the list/map switch, the filters, the position, and the name searched. */
@Composable
internal fun MapTopControls(
    criteria: SearchCriteria,
    totalResultsCount: Int,
    isLocating: Boolean,
    modeToggle: @Composable () -> Unit,
    onOpenFilters: () -> Unit,
    onClearFilters: () -> Unit,
    onClearQuery: () -> Unit,
    onLocate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        modeToggle()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MapFilterControl(
                activeFilterCount = criteria.activeFilterCount(),
                totalResultsCount = totalResultsCount,
                onClick = onOpenFilters,
                onClear = onClearFilters,
            )
            MapLocationControl(
                isLocating = isLocating,
                onClick = onLocate,
            )
        }
        // The name searched in the list narrows the map too: shown, and removable here.
        if (criteria.query.isNotBlank()) {
            MapQueryChip(query = criteria.query, onClear = onClearQuery)
        }
    }
}

/** The name searched, over the map, with a button to search no name. */
@Composable
private fun MapQueryChip(query: String, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    Surface(
        modifier = modifier.height(36.dp),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceRaised,
        contentColor = colors.textPrimary,
        shadowElevation = 4.dp,
    ) {
        Row(modifier = Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp))
            Text(
                text = query,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp).widthIn(max = 200.dp),
            )
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.search_clear_query), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun MapFilterControl(
    activeFilterCount: Int,
    totalResultsCount: Int,
    onClick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDcColors.current
    val hasActiveFilters = activeFilterCount > 0
    // Opaque over the map; active, it reads like the filters button of the list.
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(48.dp)
            .widthIn(max = 280.dp),
        shape = RoundedCornerShape(24.dp),
        color = if (hasActiveFilters) colors.water.copy(alpha = 0.16f).compositeOver(colors.surfaceRaised) else colors.surfaceRaised,
        contentColor = colors.textPrimary,
        border = if (hasActiveFilters) BorderStroke(1.dp, colors.primaryAction.copy(alpha = 0.5f)) else null,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = if (hasActiveFilters) 2.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = null,
                tint = if (hasActiveFilters) colors.primaryAction else colors.textMuted,
            )
            Text(
                text = if (hasActiveFilters) {
                    stringResource(R.string.search_filters) + " · " +
                        pluralStringResource(R.plurals.search_filters_active_count, activeFilterCount, activeFilterCount)
                } else {
                    stringResource(R.string.search_filters)
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = colors.textPrimary,
            )
            Text(
                text = pluralStringResource(R.plurals.search_results_count, totalResultsCount, totalResultsCount),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                color = colors.textSecondary,
            )
            if (hasActiveFilters) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = stringResource(R.string.search_clear_filters),
                    )
                }
            }
        }
    }
}

@Composable
private fun MapLocationControl(isLocating: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    Surface(
        modifier = modifier.size(48.dp).excludeFromBackGesture(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceRaised,
        contentColor = colors.textPrimary,
        shadowElevation = 4.dp,
    ) {
        IconButton(
            onClick = onClick,
            enabled = !isLocating,
        ) {
            if (isLocating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = colors.primaryAction,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = stringResource(R.string.map_my_location),
                    tint = colors.primaryAction,
                )
            }
        }
    }
}

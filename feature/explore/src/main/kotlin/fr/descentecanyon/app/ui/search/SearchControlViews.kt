package fr.descentecanyon.app.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.common.estimateDayLabel
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDate

/** The filters and sort buttons: one line each. [leadingDescription] names a button whose text is only a value. */
@Composable
internal fun SearchControlButton(
    text: String,
    leadingIcon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector = Icons.Default.ExpandMore,
    active: Boolean = false,
    leadingDescription: String? = null,
) {
    val dcColors = LocalDcColors.current
    // With a large font, the chevron that only says "a list opens" gives its room to the text.
    val showTrailing = trailingIcon != Icons.Default.ExpandMore || LocalDensity.current.fontScale <= 1.3f
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 40.dp),
        shape = LocalDcShapes.current.pill,
        color = if (active) dcColors.water.copy(alpha = 0.16f) else dcColors.surfaceBase,
        contentColor = dcColors.textPrimary,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) dcColors.primaryAction.copy(alpha = 0.5f) else dcColors.borderSubtle,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = leadingDescription,
                modifier = Modifier.size(18.dp),
                tint = if (active) dcColors.primaryAction else dcColors.textMuted,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showTrailing) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (active) dcColors.primaryAction else dcColors.textMuted,
                )
            }
        }
    }
}

@Composable
internal fun SearchCatalogLoadingHint(hasTypedQuery: Boolean, modifier: Modifier = Modifier) {
    SearchLoadingHint(
        text = stringResource(if (hasTypedQuery) R.string.search_catalog_loading_with_query else R.string.search_catalog_loading_idle),
        modifier = modifier,
    )
}

@Composable
internal fun SearchLoadingHint(text: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.padding(vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The switch between the list of the canyons found and their map, at the top of both. */
@Composable
internal fun ExploreModeToggle(mode: SearchResultViewMode, onModeSelected: (SearchResultViewMode) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    Surface(
        modifier = modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceRaised,
        contentColor = colors.textPrimary,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 2.dp,
    ) {
        Row(modifier = Modifier.padding(4.dp).selectableGroup()) {
            ExploreModeSegment(
                selected = mode == SearchResultViewMode.LIST,
                label = stringResource(R.string.explore_mode_list),
                icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = { onModeSelected(SearchResultViewMode.LIST) },
                modifier = Modifier.weight(1f).testTag(TestTags.EXPLORE_MODE_LIST),
            )
            ExploreModeSegment(
                selected = mode == SearchResultViewMode.MAP,
                label = stringResource(R.string.explore_mode_map),
                icon = { Icon(painterResource(R.drawable.map_search_24), contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = { onModeSelected(SearchResultViewMode.MAP) },
                modifier = Modifier.weight(1f).testTag(TestTags.EXPLORE_MODE_MAP),
            )
        }
    }
}

@Composable
private fun ExploreModeSegment(
    selected: Boolean,
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDcColors.current
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.fillMaxHeight().semantics { role = Role.Tab },
        shape = RoundedCornerShape(20.dp),
        color = if (selected) colors.primaryAction else Color.Transparent,
        contentColor = if (selected) colors.primaryActionContent else colors.textSecondary,
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            icon()
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/** The day of the estimates shown in the list: [today] or one of the next days. */
@Composable
internal fun EstimateDayChip(dayOffset: Int, today: LocalDate, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = dayOffset > 0,
            onClick = { expanded = true },
            label = { Text(estimateDayLabel(dayOffset, today.plusDays(dayOffset.toLong())), maxLines = 1) },
            trailingIcon = { Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp)) },
            modifier = Modifier.testTag(TestTags.SEARCH_ESTIMATE_DAY),
        )
        DcDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ESTIMATE_DAY_OFFSETS.forEach { index ->
                DcDropdownMenuItem(
                    text = estimateDayLabel(index, today.plusDays(index.toLong())),
                    isSelected = index == dayOffset,
                    onClick = {
                        expanded = false
                        onSelect(index)
                    },
                )
            }
        }
    }
}

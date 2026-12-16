package fr.descentecanyon.app.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.model.ZoneCountry
import fr.descentecanyon.app.domain.model.toSummary
import fr.descentecanyon.app.ui.components.CanyonSummaryCard
import fr.descentecanyon.app.ui.design.DcSectionHeader
import fr.descentecanyon.app.ui.test.TestTags

/** Before any query or filter: the canyons around the user once located, and those opened recently, available offline. */
@Composable
internal fun SearchIdleContent(
    recentCanyons: List<CanyonSummary>,
    favorites: List<CanyonSearchItem>,
    nearby: List<CanyonSearchItem>,
    criteria: SearchCriteria,
    descendedIds: Set<Int>,
    /** The flow estimates of these canyons, for the day chosen in the list (or the day of a stay). */
    estimates: Map<Int, DailyDebitPrediction>,
    onCanyonClick: (Int) -> Unit,
    onClearRecentCanyons: () -> Unit,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    /** Lists the canyons by distance from the position, asked for if needed. */
    onAroundMe: (() -> Unit)? = null,
    isLocating: Boolean = false,
    zones: List<ZoneCountry> = emptyList(),
    onZoneSelected: (String?, String?) -> Unit = { _, _ -> },
) {
    // A first visit: no canyon to show yet, so the countries to start from.
    val startFromZones = zones.isNotEmpty() && favorites.isEmpty() && nearby.isEmpty() && recentCanyons.isEmpty()
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                text = stringResource(
                    if (startFromZones) R.string.search_zone_start_hint else R.string.search_broad_results_hint,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        if (startFromZones) {
            item(key = "zones") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    onAroundMe?.let { AroundMeButton(onClick = it, isLocating = isLocating, hasNearby = false) }
                    SearchZoneTiles(zones, onZoneSelected)
                }
            }
        }
        // An outing to prepare: most often one of the user's favorites.
        if (favorites.isNotEmpty()) {
            item(key = "favorites-title") {
                DcSectionHeader(
                    title = stringResource(R.string.search_favorites_title),
                    modifier = Modifier.testTag(TestTags.SEARCH_FAVORITES),
                )
            }
            items(favorites, key = { "favorite-${it.id}" }) { canyon ->
                CanyonSummaryCard(
                    canyon = canyon.toSummary(),
                    onClick = { onCanyonClick(canyon.id) },
                    isDescended = canyon.isDescended,
                    info = distanceInfo(criteria, canyon),
                    estimate = estimates[canyon.id],
                )
            }
        }
        // Without a name in mind, the nearest canyons are the usual start: shown at once when the
        // position is known, then all of them by distance in one tap, offline.
        if (nearby.isNotEmpty()) {
            item(key = "nearby-title") {
                DcSectionHeader(title = stringResource(R.string.search_nearby_title), modifier = Modifier.testTag(TestTags.SEARCH_NEARBY))
            }
            items(nearby, key = { "nearby-${it.id}" }) { canyon ->
                CanyonSummaryCard(
                    canyon = canyon.toSummary(),
                    onClick = { onCanyonClick(canyon.id) },
                    isDescended = canyon.isDescended,
                    info = distanceInfo(criteria, canyon),
                    estimate = estimates[canyon.id],
                )
            }
        }
        onAroundMe?.takeUnless { startFromZones }?.let { onClick ->
            item(key = "around-me") {
                AroundMeButton(onClick = onClick, isLocating = isLocating, hasNearby = nearby.isNotEmpty())
            }
        }
        if (recentCanyons.isNotEmpty()) {
            item {
                DcSectionHeader(
                    title = stringResource(R.string.search_recent_title),
                    action = {
                        TextButton(onClick = onClearRecentCanyons) {
                            Text(stringResource(R.string.search_recent_clear))
                        }
                    },
                )
            }
            items(recentCanyons, key = { "recent-${it.id}" }) { canyon ->
                CanyonSummaryCard(
                    canyon = canyon,
                    onClick = { onCanyonClick(canyon.id) },
                    isDescended = canyon.id in descendedIds,
                    estimate = estimates[canyon.id],
                )
            }
        }
    }
}

@Composable
private fun AroundMeButton(onClick: () -> Unit, isLocating: Boolean, hasNearby: Boolean) {
    FilledTonalButton(
        onClick = onClick,
        enabled = !isLocating,
        modifier = Modifier.fillMaxWidth().testTag(TestTags.SEARCH_AROUND_ME),
    ) {
        if (isLocating) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Default.NearMe, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Text(
            stringResource(if (hasNearby) R.string.search_nearby_all else R.string.search_around_me),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

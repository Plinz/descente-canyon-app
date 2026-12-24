package fr.descentecanyon.app.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.SearchSortField
import fr.descentecanyon.app.domain.model.SortDirection
import fr.descentecanyon.app.domain.model.toSummary
import fr.descentecanyon.app.ui.common.asString
import fr.descentecanyon.app.ui.components.CanyonSummaryCard
import fr.descentecanyon.app.ui.components.longDayLabel
import fr.descentecanyon.app.ui.design.DcTabHeader
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.LocalDcSpacing
import fr.descentecanyon.app.ui.design.excludeFromBackGesture
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import fr.descentecanyon.app.ui.onboarding.LocalOnboarding
import fr.descentecanyon.app.ui.test.TestTags
import kotlinx.coroutines.flow.first

/** What the list pane asks of the search. */
internal class SearchListActions(
    val onQueryChanged: (String) -> Unit,
    val onClearQuery: () -> Unit,
    val onClearAllFilters: () -> Unit,
    val onClearPredictedFlow: () -> Unit,
    val onClearRecentCanyons: () -> Unit,
    val onSelectEstimateDay: (Int) -> Unit,
    val onZoneSelected: (String?, String?) -> Unit,
)

/** The list of Explorer: the search field, the filter and sort controls, then the canyons found (or what to start from). */
@Composable
internal fun SearchListPane(
    uiState: SearchUiState,
    stayPick: SearchStayPick?,
    estimates: SearchEstimates?,
    estimateDay: SearchEstimateDay,
    estimatesPending: Boolean,
    listedResults: List<CanyonSearchItem>,
    listState: LazyListState,
    activeFilters: List<ActiveFilterAction>,
    /** The tab, under the status bar; a screen of its own has its top bar above. */
    underStatusBar: Boolean,
    modeToggle: @Composable () -> Unit,
    /** The field takes the focus and brings the keyboard up, then [onQueryFocused]. */
    focusQuery: Boolean,
    onQueryFocused: () -> Unit,
    onOpenFilters: () -> Unit,
    onOpenSort: () -> Unit,
    onCanyonClick: (Int) -> Unit,
    onProposeCanyon: ((String) -> Unit)?,
    onAroundMe: (() -> Unit)?,
    actions: SearchListActions,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalDcSpacing.current
    val contentWidth = rememberDcContentWidth()
    val screenHorizontalPadding = rememberDcScreenHorizontalPadding()
    // Past the last card: clear of the bottom bar of the tabs, or of the system bar on a screen of its own. No more:
    // a short list must not scroll its first results out of sight.
    val listBottomPadding = maxOf(
        contentPadding.calculateBottomPadding(),
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    ) + spacing.lg
    val flowFilter = uiState.criteria.hasPredictedFlowFilter
    val queryFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    Box(modifier = modifier.then(if (underStatusBar) Modifier.statusBarsPadding() else Modifier)) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(contentWidth)
                .align(Alignment.TopCenter)
                .padding(horizontal = screenHorizontalPadding),
        ) {
            Spacer(modifier = Modifier.height(spacing.sm))

            // The tab's own title, as on the other tabs (not when picking a canyon for a day of a stay).
            if (underStatusBar) {
                DcTabHeader(title = stringResource(R.string.tab_explore), modifier = Modifier.padding(bottom = spacing.sm))
            }

            modeToggle()

            Spacer(modifier = Modifier.height(spacing.sm))

            stayPick?.let { pick ->
                Text(
                    stringResource(R.string.stay_picker_subtitle, longDayLabel(pick.date), pick.place.name),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = spacing.sm).testTag(TestTags.SEARCH_STAY_DAY),
                )
            }

            // Once the field is laid out (the list may only just replace the map).
            if (focusQuery) {
                val onboarding = LocalOnboarding.current
                LaunchedEffect(Unit) {
                    // A hint of the first visit dims the screen over the field: the keyboard once it is closed.
                    snapshotFlow { onboarding.currentHint }.first { it == null }
                    queryFocusRequester.requestFocus()
                    keyboardController?.show()
                    onQueryFocused()
                }
            }

            SearchQueryField(uiState, actions, queryFocusRequester)

            Spacer(modifier = Modifier.height(8.dp))

            CompactTouchTargets {
                SearchControls(uiState, onOpenFilters, onOpenSort)

                if (activeFilters.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    ActiveFilterChips(activeFilters, actions.onClearAllFilters)
                }

                ResultsCountLine(uiState, estimates, estimateDay, listedResults.size, actions.onSelectEstimateDay)
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (uiState.isLoading) {
                SearchCatalogLoadingHint(
                    hasTypedQuery = uiState.queryDraft.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            uiState.error?.let { error ->
                Text(
                    text = error.asString(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }

            if (!uiState.isLoading && uiState.isResultListDeferred) {
                SearchIdleContent(
                    recentCanyons = uiState.recentCanyons,
                    favorites = uiState.favorites,
                    nearby = uiState.nearby,
                    criteria = uiState.criteria,
                    descendedIds = uiState.descendedIds,
                    estimates = estimates?.byCanyon.orEmpty(),
                    onCanyonClick = onCanyonClick,
                    onClearRecentCanyons = actions.onClearRecentCanyons,
                    onAroundMe = onAroundMe,
                    isLocating = uiState.isLocating,
                    zones = uiState.zones,
                    onZoneSelected = actions.onZoneSelected,
                    bottomPadding = listBottomPadding,
                    modifier = Modifier.weight(1f),
                )
            } else if (!uiState.isLoading && listedResults.isEmpty() && flowFilter && estimates == null && estimatesPending) {
                SearchLoadingHint(text = stringResource(R.string.search_flow_estimates_loading), modifier = Modifier.fillMaxWidth())
            } else if (!uiState.isLoading && listedResults.isEmpty()) {
                SearchNoResults(uiState, estimates, actions.onClearPredictedFlow, onProposeCanyon)
            } else {
                SearchResultList(uiState, stayPick, estimates, listedResults, listState, listBottomPadding, onCanyonClick)
            }
        }
    }
}

@Composable
private fun SearchQueryField(uiState: SearchUiState, actions: SearchListActions, focusRequester: FocusRequester) {
    val dcColors = LocalDcColors.current
    OutlinedTextField(
        value = uiState.queryDraft,
        onValueChange = actions.onQueryChanged,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .testTag(TestTags.SEARCH_QUERY_FIELD),
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            when {
                uiState.queryDraft.isNotEmpty() -> {
                    IconButton(onClick = actions.onClearQuery, modifier = Modifier.excludeFromBackGesture()) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.search_clear_query))
                    }
                }

                uiState.isSearching -> {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
        },
        singleLine = true,
        shape = LocalDcShapes.current.xl,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = dcColors.surfaceBase,
            unfocusedContainerColor = dcColors.surfaceBase,
            disabledContainerColor = dcColors.surfaceRaised,
            focusedIndicatorColor = dcColors.primaryAction,
            unfocusedIndicatorColor = dcColors.borderSubtle,
            focusedLeadingIconColor = dcColors.primaryAction,
            unfocusedLeadingIconColor = dcColors.textMuted,
        ),
    )
}

/** The filters and the sort, as two buttons that say what is chosen. */
@Composable
private fun SearchControls(uiState: SearchUiState, onOpenFilters: () -> Unit, onOpenSort: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val filters = stringResource(R.string.search_filters)
        SearchControlButton(
            text = if (uiState.activeFilterCount > 0) "$filters · ${uiState.activeFilterCount}" else filters,
            leadingIcon = Icons.Default.Tune,
            active = uiState.activeFilterCount > 0,
            onClick = onOpenFilters,
            modifier = Modifier.weight(1f),
        )

        SearchControlButton(
            text = sortLabel(uiState.criteria.sortField),
            leadingIcon = Icons.AutoMirrored.Filled.Sort,
            leadingDescription = stringResource(R.string.search_sort_title),
            trailingIcon = when {
                uiState.criteria.sortField == SearchSortField.RELEVANCE -> Icons.Default.ExpandMore
                uiState.criteria.sortDirection == SortDirection.ASC -> Icons.Default.ArrowUpward
                else -> Icons.Default.ArrowDownward
            },
            onClick = onOpenSort,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ActiveFilterChips(filters: List<ActiveFilterAction>, onClearAll: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        filters.forEach { filter ->
            FilterChip(
                selected = true,
                onClick = filter.onRemove,
                label = { Text(filter.label) },
                trailingIcon = { Icon(Icons.Default.Clear, contentDescription = null) },
            )
        }
        // Lower than a button on its own: it often wraps under the chips.
        TextButton(
            onClick = onClearAll,
            modifier = Modifier.heightIn(min = 32.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(stringResource(R.string.search_clear_filters))
        }
    }
}

/** How many canyons, and the day of the estimates (under the count when the line is too short for both). */
@Composable
private fun ResultsCountLine(
    uiState: SearchUiState,
    estimates: SearchEstimates?,
    estimateDay: SearchEstimateDay,
    listedCount: Int,
    onSelectEstimateDay: (Int) -> Unit,
) {
    val flowFilter = uiState.criteria.hasPredictedFlowFilter
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            // Without query nor filter nothing is listed: the count is the catalog size, not results.
            text = when {
                uiState.isResultListDeferred ->
                    pluralStringResource(
                        R.plurals.search_catalog_count,
                        uiState.totalResultsCount,
                        uiState.totalResultsCount,
                    )

                flowFilter && estimates != null -> pluralStringResource(
                    R.plurals.search_estimate_results,
                    listedCount,
                    listedCount,
                    estimates.candidateIds.size,
                )

                flowFilter -> pluralStringResource(R.plurals.search_results_count, 0, 0)

                else -> pluralStringResource(
                    R.plurals.search_results_count,
                    uiState.totalResultsCount,
                    uiState.totalResultsCount,
                )
            },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, end = 8.dp, bottom = 6.dp),
        )
        // The flow filter itself is in the filters, on this day.
        estimateDay.dayOffset?.takeIf { estimates != null || flowFilter || it > 0 }?.let { offset ->
            EstimateDayChip(dayOffset = offset, today = estimateDay.date.minusDays(offset.toLong()), onSelect = onSelectEstimateDay)
        }
    }
}

@Composable
private fun SearchNoResults(
    uiState: SearchUiState,
    estimates: SearchEstimates?,
    onClearPredictedFlow: () -> Unit,
    onProposeCanyon: ((String) -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.no_results),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Nothing estimated within the flow range, or no estimate at all for that day.
        if (uiState.criteria.hasPredictedFlowFilter && uiState.results.isNotEmpty()) {
            Text(
                text = stringResource(
                    if (estimates == null) R.string.search_flow_filter_no_estimates else R.string.search_flow_filter_no_match,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            TextButton(onClick = onClearPredictedFlow) {
                Text(stringResource(R.string.search_flow_filter_clear))
            }
        }
        // A name found nowhere: the canyon may be missing from the app.
        val query = uiState.queryDraft.trim()
        if (onProposeCanyon != null && query.isNotEmpty()) {
            Text(
                text = stringResource(R.string.search_propose_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { onProposeCanyon(query) },
                modifier = Modifier.testTag(TestTags.SEARCH_PROPOSE_CANYON),
            ) {
                Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.search_propose_action), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun ColumnScope.SearchResultList(
    uiState: SearchUiState,
    stayPick: SearchStayPick?,
    estimates: SearchEstimates?,
    results: List<CanyonSearchItem>,
    listState: LazyListState,
    bottomPadding: Dp,
    onCanyonClick: (Int) -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(results, key = { it.id }) { canyon ->
            CanyonSummaryCard(
                canyon = canyon.toSummary(),
                onClick = { onCanyonClick(canyon.id) },
                isDescended = canyon.isDescended,
                info = stayPick?.let { pick -> driveInfo(pick, canyon) } ?: distanceInfo(uiState.criteria, canyon),
                plannedOn = stayPick?.plannedOn?.get(canyon.id),
                estimate = estimates?.byCanyon?.get(canyon.id),
            )
        }
    }
}

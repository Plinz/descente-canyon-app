package fr.descentecanyon.app.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.IntRangeFilter
import fr.descentecanyon.app.domain.model.LogbookFilter
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.ORDINAL_DEBIT_LEVELS
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.model.SearchSortField
import fr.descentecanyon.app.domain.model.ZoneCountry
import fr.descentecanyon.app.ui.components.CotationGuideDialog
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.components.debitRangeWord
import fr.descentecanyon.app.ui.components.longDayLabel
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.DcSectionHeader
import fr.descentecanyon.app.ui.design.DcSelectField
import fr.descentecanyon.app.ui.design.DcZonePickerSheet
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.design.zoneFieldValue
import fr.descentecanyon.app.ui.test.TestTags
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchFiltersSheet(
    uiState: SearchFiltersSheetState,
    onDismiss: () -> Unit,
    onCriteriaChanged: (SearchCriteria) -> Unit,
    onClearAll: () -> Unit,
    /** Today plus this many days (0 to 2): the day of the flow estimates and of their filter. */
    onEstimateDaySelected: (Int) -> Unit = {},
) {
    val criteria = uiState.criteria
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalDcColors.current
    val shapes = LocalDcShapes.current
    var showZonePicker by rememberSaveable { mutableStateOf(false) }
    var showCotationGuide by rememberSaveable { mutableStateOf(false) }
    if (showCotationGuide) CotationGuideDialog(cotation = null, onDismiss = { showCotationGuide = false })

    if (showZonePicker) {
        DcZonePickerSheet(
            zones = uiState.zones,
            selectedCountry = criteria.selectedCountry,
            selectedSubdivision = criteria.selectedDepartment,
            subtitle = stringResource(R.string.search_zone_filter_hint),
            onZoneSelected = { country, subdivision ->
                onCriteriaChanged(criteria.copy(selectedCountry = country, selectedDepartment = subdivision))
            },
            onDismiss = { showZonePicker = false },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = colors.backgroundElevated,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DcSectionHeader(
                title = stringResource(R.string.search_filters_title),
                subtitle = pluralStringResource(R.plurals.search_results_count, uiState.totalResultsCount, uiState.totalResultsCount),
                action = {
                    TextButton(onClick = onClearAll) { Text(stringResource(R.string.search_clear_filters)) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                },
            )

            FilterSection(title = stringResource(R.string.location)) {
                DcSelectField(
                    icon = Icons.Default.Place,
                    label = stringResource(R.string.zone_filter_title),
                    value = zoneFieldValue(criteria.selectedCountry, criteria.selectedDepartment),
                    isActive = criteria.selectedCountry != null,
                    enabled = uiState.zones.isNotEmpty() || criteria.selectedCountry != null,
                    onClick = { showZonePicker = true },
                    onClear = { onCriteriaChanged(criteria.copy(selectedCountry = null, selectedDepartment = null)) },
                )
                // Around the user's position, or the place of a stay: only once that point is known.
                if (criteria.hasReferencePoint) {
                    Text(
                        stringResource(R.string.search_filter_distance),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textSecondary,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchCriteria.MAX_DISTANCES_KM.forEach { km ->
                            FilterChip(
                                selected = criteria.maxDistanceKm == km,
                                onClick = { onCriteriaChanged(criteria.copy(maxDistanceKm = km.takeIf { criteria.maxDistanceKm != it })) },
                                label = { Text(stringResource(R.string.search_distance_km, km)) },
                                modifier = Modifier.testTag(TestTags.searchDistance(km)),
                            )
                        }
                    }
                }
            }

            PredictedFlowSection(
                criteria = criteria,
                day = uiState.estimateDay,
                onDaySelected = onEstimateDaySelected,
                onCriteriaChanged = onCriteriaChanged,
            )

            FilterSection(title = stringResource(R.string.search_filter_cotation)) {
                RangeDropdownRow(
                    label = stringResource(R.string.search_filter_vertical),
                    range = criteria.verticalRange,
                    options = (1..7).toList(),
                    optionLabel = { "V$it" },
                    onRangeChanged = { onCriteriaChanged(criteria.copy(verticalRange = it)) },
                )
                RangeDropdownRow(
                    label = stringResource(R.string.search_filter_aquatic),
                    range = criteria.aquaticRange,
                    options = (1..7).toList(),
                    optionLabel = { "A$it" },
                    onRangeChanged = { onCriteriaChanged(criteria.copy(aquaticRange = it)) },
                )
                RangeDropdownRow(
                    label = stringResource(R.string.search_filter_engagement),
                    range = criteria.engagementRange,
                    options = (1..6).toList(),
                    optionLabel = { CotationRating.engagementLabel(it) },
                    onRangeChanged = { onCriteriaChanged(criteria.copy(engagementRange = it)) },
                )
                TextButton(onClick = { showCotationGuide = true }) { Text(stringResource(R.string.cotation_guide_title)) }
            }

            FilterSection(title = stringResource(R.string.search_filter_interests_title)) {
                ValueDropdownField(
                    label = stringResource(R.string.search_filter_interest_min),
                    selected = criteria.interestMin,
                    options = listOf(1f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f),
                    optionLabel = { if (it % 1f == 0f) it.toInt().toString() else String.format(Locale.getDefault(), "%.1f", it) },
                    onSelected = { onCriteriaChanged(criteria.copy(interestMin = it)) },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = criteria.favoritesOnly,
                        onClick = { onCriteriaChanged(criteria.copy(favoritesOnly = !criteria.favoritesOnly)) },
                        label = { Text(stringResource(R.string.search_filter_favorites)) },
                    )
                    LogbookFilterChip(
                        criteria,
                        LogbookFilter.DESCENDED,
                        stringResource(R.string.search_filter_descended),
                        onCriteriaChanged,
                    )
                    LogbookFilterChip(
                        criteria,
                        LogbookFilter.NOT_DESCENDED,
                        stringResource(R.string.search_filter_not_descended),
                        onCriteriaChanged,
                    )
                    FilterChip(
                        selected = criteria.regulationOnly,
                        onClick = { onCriteriaChanged(criteria.copy(regulationOnly = !criteria.regulationOnly)) },
                        label = { Text(stringResource(R.string.search_filter_regulated_only)) },
                    )
                    FilterChip(
                        selected = criteria.shuttleOnly,
                        onClick = { onCriteriaChanged(criteria.copy(shuttleOnly = !criteria.shuttleOnly)) },
                        label = { Text(stringResource(R.string.search_filter_shuttle_only)) },
                    )
                }
            }

            FilterSection(title = stringResource(R.string.search_filter_numeric_title)) {
                NumericRangeRow(stringResource(R.string.altitude), criteria.altitudeRange) {
                    onCriteriaChanged(criteria.copy(altitudeRange = it))
                }
                NumericRangeRow(stringResource(R.string.elevation), criteria.elevationRange) {
                    onCriteriaChanged(criteria.copy(elevationRange = it))
                }
                NumericRangeRow(stringResource(R.string.length), criteria.lengthRange) {
                    onCriteriaChanged(criteria.copy(lengthRange = it))
                }
                NumericRangeRow(stringResource(R.string.max_waterfall), criteria.maxWaterfallRange) {
                    onCriteriaChanged(criteria.copy(maxWaterfallRange = it))
                }
                NumericRangeRow(stringResource(R.string.rope), criteria.ropeRange) { onCriteriaChanged(criteria.copy(ropeRange = it)) }
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = shapes.xl,
            ) {
                Text(stringResource(R.string.search_filters_show_results))
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

data class SearchFiltersSheetState(
    val criteria: SearchCriteria,
    val zones: List<ZoneCountry>,
    val totalResultsCount: Int,
    val estimateDay: SearchEstimateDay,
)

/**
 * The flow estimate of a day, from one level to another: today or one of the next two days, or the day of a
 * stay (estimated only up to the day after tomorrow).
 */
@Composable
private fun PredictedFlowSection(
    criteria: SearchCriteria,
    day: SearchEstimateDay,
    onDaySelected: (Int) -> Unit,
    onCriteriaChanged: (SearchCriteria) -> Unit,
) {
    val colors = LocalDcColors.current
    FilterSection(title = stringResource(R.string.search_filter_flow_title)) {
        val offset = day.dayOffset
        if (offset != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ESTIMATE_DAY_LABELS.forEachIndexed { index, label ->
                    FilterChip(
                        selected = offset == index,
                        onClick = { onDaySelected(index) },
                        label = { Text(stringResource(label)) },
                        modifier = Modifier.testTag(TestTags.searchFlowDay(index)),
                    )
                }
            }
        } else {
            Text(
                stringResource(R.string.search_filter_flow_stay_day, longDayLabel(day.date, capitalized = false)),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
            if (!day.isEstimated) {
                Text(
                    stringResource(R.string.search_filter_flow_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            }
        }
        val levelLabels = ORDINAL_DEBIT_LEVELS.associateWith { debitLevelShortLabel(it) }
        val min = criteria.predictedFlowMin
        val max = criteria.predictedFlowMax
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Each end offers only the levels on its side of the other one.
            ValueDropdownField(
                label = stringResource(R.string.search_filter_min),
                selected = min,
                options = ORDINAL_DEBIT_LEVELS.filter { max == null || it.ordinal <= max.ordinal },
                optionLabel = levelLabels::getValue,
                enabled = day.isEstimated || criteria.hasPredictedFlowFilter,
                modifier = Modifier.weight(1f).testTag(TestTags.SEARCH_FLOW_MIN),
                onSelected = { onCriteriaChanged(criteria.copy(predictedFlowMin = it)) },
            )
            ValueDropdownField(
                label = stringResource(R.string.search_filter_max),
                selected = max,
                options = ORDINAL_DEBIT_LEVELS.filter { min == null || it.ordinal >= min.ordinal },
                optionLabel = levelLabels::getValue,
                enabled = day.isEstimated || criteria.hasPredictedFlowFilter,
                modifier = Modifier.weight(1f).testTag(TestTags.SEARCH_FLOW_MAX),
                onSelected = { onCriteriaChanged(criteria.copy(predictedFlowMax = it)) },
            )
        }
        Text(
            stringResource(R.string.search_filter_flow_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }
}

private val ESTIMATE_DAY_LABELS = listOf(R.string.prediction_today, R.string.prediction_tomorrow, R.string.prediction_day_after_tomorrow)

/** One of the two logbook choices; a second tap goes back to every canyon. */
@Composable
private fun LogbookFilterChip(criteria: SearchCriteria, filter: LogbookFilter, label: String, onCriteriaChanged: (SearchCriteria) -> Unit) {
    FilterChip(
        selected = criteria.logbookFilter == filter,
        onClick = {
            onCriteriaChanged(criteria.copy(logbookFilter = if (criteria.logbookFilter == filter) LogbookFilter.ALL else filter))
        },
        label = { Text(label) },
    )
}

@Composable
private fun FilterSection(title: String, content: @Composable () -> Unit) {
    DcCard(
        modifier = Modifier.fillMaxWidth(),
        variant = DcCardVariant.Surface,
        contentPadding = 14.dp,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = LocalDcColors.current.textPrimary)
            content()
        }
    }
}

@Composable
private fun RangeDropdownRow(
    label: String,
    range: IntRangeFilter,
    options: List<Int>,
    optionLabel: (Int) -> String,
    onRangeChanged: (IntRangeFilter) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ValueDropdownField(
                label = stringResource(R.string.search_filter_min),
                selected = range.min,
                options = options,
                optionLabel = optionLabel,
                modifier = Modifier.weight(1f),
                onSelected = { onRangeChanged(range.copy(min = it)) },
            )
            ValueDropdownField(
                label = stringResource(R.string.search_filter_max),
                selected = range.max,
                options = options,
                optionLabel = optionLabel,
                modifier = Modifier.weight(1f),
                onSelected = { onRangeChanged(range.copy(max = it)) },
            )
        }
    }
}

@Composable
private fun NumericRangeRow(label: String, range: IntRangeFilter, onRangeChanged: (IntRangeFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumericField(
                label = stringResource(R.string.search_filter_min),
                value = range.min?.toString().orEmpty(),
                modifier = Modifier.weight(1f),
                onValueChange = { onRangeChanged(range.copy(min = it.toIntOrNull())) },
            )
            NumericField(
                label = stringResource(R.string.search_filter_max),
                value = range.max?.toString().orEmpty(),
                modifier = Modifier.weight(1f),
                onValueChange = { onRangeChanged(range.copy(max = it.toIntOrNull())) },
            )
        }
    }
}

@Composable
private fun NumericField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { next -> if (next.all(Char::isDigit) || next.isBlank()) onValueChange(next) },
        modifier = modifier,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
}

/** A few values under a field, "any" first; the chosen one is checked. */
@Composable
private fun <T> ValueDropdownField(
    label: String,
    selected: T?,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelected: (T?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val anyLabel = stringResource(R.string.search_filter_any)
    Box(modifier = modifier) {
        DcSelectField(
            label = label,
            value = selected?.let(optionLabel) ?: anyLabel,
            isActive = selected != null,
            enabled = enabled,
            onClick = { expanded = true },
        )
        DcDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DcDropdownMenuItem(
                text = anyLabel,
                isSelected = selected == null,
                onClick = {
                    expanded = false
                    onSelected(null)
                },
            )
            options.forEach { option ->
                DcDropdownMenuItem(
                    text = optionLabel(option),
                    isSelected = option == selected,
                    onClick = {
                        expanded = false
                        onSelected(option)
                    },
                )
            }
        }
    }
}

data class ActiveFilterAction(val label: String, val onRemove: () -> Unit)

@Composable
fun buildActiveFilterActions(uiState: SearchUiState, viewModel: SearchViewModel): List<ActiveFilterAction> {
    val criteria = uiState.criteria
    val favoritesLabel = stringResource(R.string.search_filter_favorites)
    val descendedLabel = stringResource(R.string.search_filter_descended)
    val notDescendedLabel = stringResource(R.string.search_filter_not_descended)
    val interestMinLabel = stringResource(R.string.search_filter_interest_min)
    val regulationsLabel = stringResource(R.string.regulations)
    val shuttleLabel = stringResource(R.string.shuttle)
    val altitudeLabel = stringResource(R.string.altitude)
    val elevationLabel = stringResource(R.string.elevation)
    val lengthLabel = stringResource(R.string.length)
    val maxWaterfallLabel = stringResource(R.string.max_waterfall)
    val ropeLabel = stringResource(R.string.rope)
    val distanceLabel = criteria.maxDistanceKm?.let { stringResource(R.string.search_filter_distance_active, it) }
    val flowLabel = predictedFlowLabel(criteria.predictedFlowMin, criteria.predictedFlowMax)
    return buildList {
        if (criteria.favoritesOnly) {
            add(
                ActiveFilterAction(favoritesLabel) {
                    viewModel.onCriteriaChanged(criteria.copy(favoritesOnly = false))
                },
            )
        }
        if (criteria.logbookFilter != LogbookFilter.ALL) {
            val label = if (criteria.logbookFilter == LogbookFilter.DESCENDED) descendedLabel else notDescendedLabel
            add(ActiveFilterAction(label) { viewModel.onCriteriaChanged(criteria.copy(logbookFilter = LogbookFilter.ALL)) })
        }
        criteria.selectedCountry?.let { add(ActiveFilterAction(it, viewModel::clearCountry)) }
        criteria.selectedDepartment?.let { add(ActiveFilterAction(it, viewModel::clearDepartment)) }
        distanceLabel?.takeIf { criteria.hasReferencePoint }?.let { label ->
            add(ActiveFilterAction(label) { viewModel.onCriteriaChanged(criteria.copy(maxDistanceKm = null)) })
        }
        flowLabel?.let { add(ActiveFilterAction(it, viewModel::clearPredictedFlow)) }
        criteria.verticalRange.takeIf(IntRangeFilter::isActive)?.let {
            add(ActiveFilterAction(rangeLabel("V", it)) { viewModel.onCriteriaChanged(criteria.copy(verticalRange = IntRangeFilter())) })
        }
        criteria.aquaticRange.takeIf(IntRangeFilter::isActive)?.let {
            add(ActiveFilterAction(rangeLabel("A", it)) { viewModel.onCriteriaChanged(criteria.copy(aquaticRange = IntRangeFilter())) })
        }
        criteria.engagementRange.takeIf(IntRangeFilter::isActive)?.let {
            add(
                ActiveFilterAction(engagementRangeLabel(it)) {
                    viewModel.onCriteriaChanged(criteria.copy(engagementRange = IntRangeFilter()))
                },
            )
        }
        criteria.interestMin?.let {
            add(ActiveFilterAction("$interestMinLabel >= $it") { viewModel.onCriteriaChanged(criteria.copy(interestMin = null)) })
        }
        if (criteria.regulationOnly) {
            add(
                ActiveFilterAction(regulationsLabel) {
                    viewModel.onCriteriaChanged(criteria.copy(regulationOnly = false))
                },
            )
        }
        if (criteria.shuttleOnly) add(ActiveFilterAction(shuttleLabel) { viewModel.onCriteriaChanged(criteria.copy(shuttleOnly = false)) })
        criteria.altitudeRange.takeIf(IntRangeFilter::isActive)?.let {
            add(
                ActiveFilterAction("$altitudeLabel ${plainRangeLabel(it)}") {
                    viewModel.onCriteriaChanged(criteria.copy(altitudeRange = IntRangeFilter()))
                },
            )
        }
        criteria.elevationRange.takeIf(IntRangeFilter::isActive)?.let {
            add(
                ActiveFilterAction("$elevationLabel ${plainRangeLabel(it)}") {
                    viewModel.onCriteriaChanged(criteria.copy(elevationRange = IntRangeFilter()))
                },
            )
        }
        criteria.lengthRange.takeIf(IntRangeFilter::isActive)?.let {
            add(
                ActiveFilterAction("$lengthLabel ${plainRangeLabel(it)}") {
                    viewModel.onCriteriaChanged(criteria.copy(lengthRange = IntRangeFilter()))
                },
            )
        }
        criteria.maxWaterfallRange.takeIf(IntRangeFilter::isActive)?.let {
            add(
                ActiveFilterAction("$maxWaterfallLabel ${plainRangeLabel(it)}") {
                    viewModel.onCriteriaChanged(criteria.copy(maxWaterfallRange = IntRangeFilter()))
                },
            )
        }
        criteria.ropeRange.takeIf(IntRangeFilter::isActive)?.let {
            add(
                ActiveFilterAction("$ropeLabel ${plainRangeLabel(it)}") {
                    viewModel.onCriteriaChanged(criteria.copy(ropeRange = IntRangeFilter()))
                },
            )
        }
    }
}

/**
 * "Débit filet à correct", "Débit correct ou plus", "Débit gros ou moins", "Débit crue" (nothing above it): the flow
 * range of a filter, null without one.
 */
@Composable
private fun predictedFlowLabel(min: NiveauDebit?, max: NiveauDebit?): String? {
    if (min == null && max == null) return null
    val low = min ?: ORDINAL_DEBIT_LEVELS.first()
    val high = max ?: ORDINAL_DEBIT_LEVELS.last()
    return when {
        low == high -> stringResource(R.string.search_filter_flow_exactly, debitRangeWord(low))
        min == null -> stringResource(R.string.search_filter_flow_at_most, debitRangeWord(high))
        max == null -> stringResource(R.string.search_filter_flow_at_least, debitRangeWord(low))
        else -> stringResource(R.string.search_filter_flow_between, debitRangeWord(low), debitRangeWord(high))
    }
}

@Composable
fun sortLabel(field: SearchSortField): String = when (field) {
    SearchSortField.RELEVANCE -> stringResource(R.string.search_sort_relevance)
    SearchSortField.NAME -> stringResource(R.string.search_sort_name)
    SearchSortField.INTEREST -> stringResource(R.string.search_sort_interest)
    SearchSortField.POPULARITY -> stringResource(R.string.search_sort_popularity)
    SearchSortField.DIFFICULTY -> stringResource(R.string.search_sort_difficulty)
    SearchSortField.ELEVATION -> stringResource(R.string.search_sort_elevation)
    SearchSortField.LENGTH -> stringResource(R.string.search_sort_length)
    SearchSortField.MAX_WATERFALL -> stringResource(R.string.search_sort_max_waterfall)
    SearchSortField.DISTANCE -> stringResource(R.string.search_sort_distance)
}

private fun rangeLabel(prefix: String, range: IntRangeFilter): String = when {
    range.min != null && range.max != null -> "$prefix ${range.min}-${range.max}"
    range.min != null -> "$prefix >= ${range.min}"
    range.max != null -> "$prefix <= ${range.max}"
    else -> prefix
}

private fun engagementRangeLabel(range: IntRangeFilter): String {
    fun format(value: Int?): String = CotationRating.engagementLabel(value)
    return when {
        range.min != null && range.max != null -> "E ${format(range.min)}-${format(range.max)}"
        range.min != null -> "E >= ${format(range.min)}"
        range.max != null -> "E <= ${format(range.max)}"
        else -> "E"
    }
}

private fun plainRangeLabel(range: IntRangeFilter): String = when {
    range.min != null && range.max != null -> "${range.min}-${range.max}"
    range.min != null -> ">= ${range.min}"
    range.max != null -> "<= ${range.max}"
    else -> ""
}

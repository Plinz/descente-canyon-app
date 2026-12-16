package fr.descentecanyon.app.ui.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.IntRangeFilter
import fr.descentecanyon.app.domain.model.LogbookFilter
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.ORDINAL_DEBIT_LEVELS
import fr.descentecanyon.app.ui.components.debitRangeWord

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

package fr.descentecanyon.app.ui.home

import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.ForumActiveTopic
import fr.descentecanyon.app.domain.model.ZoneCountry
import fr.descentecanyon.app.domain.model.buildZoneTree
import fr.descentecanyon.app.domain.model.forumCategoryKey
import fr.descentecanyon.app.domain.model.subdivisionsFor

internal data class DebitPresentation(
    val visibleItems: List<Debit>,
    val countries: List<ZoneCountry>,
    val filteredCount: Int,
    val canLoadMore: Boolean,
)

/** What the debit feed shows: the reports in the chosen zone, [visibleLimit] of them, and the zones to choose from. */
internal fun buildDebitPresentation(
    allDebits: List<Debit>,
    catalog: List<CanyonSearchItem>,
    filter: HomeDebitGeoFilterState,
    visibleLimit: Int,
): DebitPresentation {
    val debitCanyonIds = allDebits.mapTo(HashSet()) { it.canyonId }
    val reportedCanyons = catalog.filter { it.id in debitCanyonIds }.associateBy { it.id }

    val filteredDebits = if (!filter.hasActiveFilter()) {
        allDebits
    } else {
        val matchingIds = reportedCanyons.values.asSequence()
            .filter { it.matchesCountry(filter.selectedCountry) }
            .filter { it.matchesDepartment(filter.selectedCountry, filter.selectedDepartment) }
            .map { it.id }
            .toSet()
        allDebits.filter { it.canyonId in matchingIds }
    }
    val effectiveLimit = visibleLimit.coerceAtLeast(0)

    return DebitPresentation(
        visibleItems = filteredDebits.take(effectiveLimit),
        // Counted per report: a canyon with three recent reports weighs three.
        countries = buildZoneTree(allDebits.mapNotNull { reportedCanyons[it.canyonId] }),
        filteredCount = filteredDebits.size,
        canLoadMore = filteredDebits.size > effectiveLimit,
    )
}

internal data class ForumPresentation(
    val visibleTopics: List<ForumActiveTopic>,
    val topicCounts: Map<String, Int>,
    val totalTopicCount: Int,
)

/** What the forum feed shows: the topics of the chosen forum, and how many each forum holds. */
internal fun buildForumPresentation(allTopics: List<ForumActiveTopic>, selectedCategoryKey: String?): ForumPresentation {
    val visible = if (selectedCategoryKey == null) {
        allTopics
    } else {
        allTopics.filter { topic -> forumCategoryKey(topic.forumId, topic.forumName) == selectedCategoryKey }
    }
    return ForumPresentation(
        visibleTopics = visible,
        topicCounts = allTopics.groupingBy { topic -> forumCategoryKey(topic.forumId, topic.forumName) }.eachCount(),
        totalTopicCount = allTopics.size,
    )
}

/** The place each catalog canyon is shown with on the reports: department and country. */
internal fun canyonPlacesOf(catalog: List<CanyonSearchItem>): Map<Int, String> = catalog.associate { item ->
    item.id to listOfNotNull(item.departement, item.pays.takeIf { it.isNotBlank() }).distinct().joinToString(", ")
}

private fun CanyonSearchItem.matchesCountry(country: String?): Boolean = country == null || countryTokens.any {
    it.equals(country, ignoreCase = true)
}

private fun CanyonSearchItem.matchesDepartment(country: String?, department: String?): Boolean =
    department == null || subdivisionsFor(country).any {
        it.equals(department, ignoreCase = true)
    }

package fr.descentecanyon.app.ui.home

import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.ForumActiveTopic
import fr.descentecanyon.app.domain.model.ForumCategory
import fr.descentecanyon.app.domain.model.HomeFeedType
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.ZoneCountry
import fr.descentecanyon.app.domain.model.forumCategoryKey
import java.time.LocalDate
import java.time.ZoneId

enum class HomeFeedNotice {
    OFFLINE_BANNER,
    OFFLINE_EMPTY,
    STALE_BANNER,
    SERVICE_UNAVAILABLE,
}

data class HomeFeedSectionState<T>(
    val items: List<T> = emptyList(),
    val isLoading: Boolean = false,
    val notice: HomeFeedNotice? = null,
    val lastSyncedAtEpochMs: Long? = null,
)

data class HomeDebitGeoFilterState(
    val selectedCountry: String? = null,
    val selectedDepartment: String? = null,
    /** The countries of the latest reports, each with its subdivisions, in alphabetical order. */
    val countries: List<ZoneCountry> = emptyList(),
    val totalCount: Int = 0,
    val filteredCount: Int = 0,
    val canLoadMore: Boolean = false,
) {
    fun hasActiveFilter(): Boolean = selectedCountry != null || selectedDepartment != null
}

data class HomeForumFilterState(
    val selectedCategoryKey: String? = null,
    /** The forums in the order of the site's forum index. */
    val availableCategories: List<ForumCategory> = emptyList(),
    /** How many of the active topics each forum holds, by category key. */
    val topicCounts: Map<String, Int> = emptyMap(),
    val totalTopicCount: Int = 0,
) {
    fun hasActiveFilter(): Boolean = selectedCategoryKey != null

    fun selectedCategory(): ForumCategory? = selectedCategoryKey?.let { key -> availableCategories.firstOrNull { it.key() == key } }
}

internal fun ForumCategory.key(): String = forumCategoryKey(forumId, forumName)

data class HomeUiState(
    val selectedFeed: HomeFeedType = HomeFeedType.DEBITS,
    val isOnline: Boolean = true,
    val debitFeed: HomeFeedSectionState<Debit> = HomeFeedSectionState(),
    val forumFeed: HomeFeedSectionState<ForumActiveTopic> = HomeFeedSectionState(),
    val debitGeoFilter: HomeDebitGeoFilterState = HomeDebitGeoFilterState(),
    val forumFilter: HomeForumFilterState = HomeForumFilterState(),
    val isLocalCanyonCatalogLoaded: Boolean = false,
    val localCanyonIds: Set<Int> = emptySet(),
    /** Department and country of each catalog canyon, shown on the reports. */
    val canyonPlaces: Map<Int, String> = emptyMap(),
    val followedForumCategoryKeys: Set<String> = emptySet(),
    val followedForumThreadIds: Set<Int> = emptySet(),
    /** Debit reports written offline and not sent yet. */
    val pendingDebitCount: Int = 0,
    /** The outing under way, until the user is back. */
    val activeOuting: PlannedOuting? = null,
    /** The next outings planned. */
    val upcomingOutings: List<PlannedOuting> = emptyList(),
    /** The stay under way, else the next one within a week. */
    val stay: HomeStay? = null,
    /** The zone of each canyon of the outings shown, where their hours are told. */
    val canyonZones: Map<Int, ZoneId> = emptyMap(),
)

/** A stay on the home screen: where, and what is planned today and tomorrow while it lasts. */
data class HomeStay(
    val stay: Stay,
    val placeName: String?,
    /** The day it was read on. */
    val today: LocalDate,
    /** Today and tomorrow, those the stay covers. */
    val days: List<HomeStayDay> = emptyList(),
    /** Its outings planned. */
    val outings: Int = 0,
)

/** The titles of the outings planned on [date]. */
data class HomeStayDay(val date: LocalDate, val outings: List<String>)

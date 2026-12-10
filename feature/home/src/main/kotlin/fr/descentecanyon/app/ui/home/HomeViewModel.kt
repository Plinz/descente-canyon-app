package fr.descentecanyon.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.ForumActiveTopic
import fr.descentecanyon.app.domain.model.ForumCategory
import fr.descentecanyon.app.domain.model.HomeFeedType
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.ReportZone
import fr.descentecanyon.app.domain.model.agenda
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import fr.descentecanyon.app.domain.repository.DebitSubmissionRepository
import fr.descentecanyon.app.domain.repository.ForumRepository
import fr.descentecanyon.app.domain.repository.NotificationCenterRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.PlaceRepository
import fr.descentecanyon.app.domain.repository.PreferencesRepository
import fr.descentecanyon.app.domain.repository.StayRepository
import fr.descentecanyon.app.domain.usecase.EndOutingUseCase
import fr.descentecanyon.app.domain.usecase.ObserveCanyonZonesUseCase
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val debitRepository: DebitRepository,
    private val forumRepository: ForumRepository,
    private val canyonRepository: CanyonRepository,
    private val connectivityObserver: ConnectivityObserver,
    private val preferencesRepository: PreferencesRepository,
    private val notificationCenterRepository: NotificationCenterRepository,
    private val debitSubmissionRepository: DebitSubmissionRepository,
    private val outingRepository: OutingRepository,
    private val stayRepository: StayRepository,
    private val placeRepository: PlaceRepository,
    private val endOutingUseCase: EndOutingUseCase,
    private val clock: Clock,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var latestDebitsJob: Job? = null
    private var activeTopicsJob: Job? = null
    private var previousOnline: Boolean? = null
    private var hasUserSelectedFeed = false
    private var hasUserSelectedZone = false
    private var allLatestDebits: List<Debit> = emptyList()
    private var searchCatalog: List<CanyonSearchItem> = emptyList()
    private var visibleDebitLimit = LATEST_DEBITS_PAGE_SIZE
    private var allForumTopics: List<ForumActiveTopic> = emptyList()

    init {
        observeConnectivity()
        observeSearchCatalog()
        observeTrackedForumCategories()
        observePendingDebits()
        observeOutings()
        restoreHomeState()
    }

    private data class HomeOutings(
        val underway: PlannedOuting?,
        val upcoming: List<PlannedOuting>,
        val stay: HomeStay?,
        val zones: Map<Int, ZoneId>,
    )

    /** The outing under way, the stay and the next outings; those of the stay shown are in its card, not listed again. */
    private fun observeOutings() {
        viewModelScope.launch {
            val zones = outingRepository.observeAll()
                .map { outings -> outings.flatMap { it.canyonIds }.toSet() }
                .distinctUntilChanged()
                .flatMapLatest { ids -> ObserveCanyonZonesUseCase(canyonRepository)(ids) }
            combine(outingRepository.observeAll().agenda(clock), homeStay(), zones) { agenda, stay, zones ->
                HomeOutings(agenda.underway, agenda.upcoming.filterNot { stay?.stay?.includes(it) == true }, stay, zones)
            }.collect { (underway, upcoming, stay, zones) ->
                _uiState.update {
                    it.copy(
                        activeOuting = underway,
                        upcomingOutings = upcoming.take(UPCOMING_OUTINGS_SHOWN),
                        stay = stay,
                        canyonZones = zones,
                    )
                }
            }
        }
    }

    /** On the campsite, the day's plan is one tap away; a stay starting soon is a reminder to prepare it. */
    private fun homeStay(): Flow<HomeStay?> = combine(
        stayRepository.observeAll(),
        placeRepository.observeAll(),
        outingRepository.observeAll(),
        clock.todayFlow(),
    ) { stays, places, outings, today ->
        buildHomeStay(stays, places, outings, today, clock.zone)
    }.distinctUntilChanged()

    /** "I'm back": the outing goes to the logbook and its notifications are cancelled. */
    fun endOuting() {
        val outing = uiState.value.activeOuting ?: return
        viewModelScope.launch { endOutingUseCase(outing.id) }
    }

    private fun observePendingDebits() {
        viewModelScope.launch {
            debitSubmissionRepository.observePendingCount().collect { count ->
                _uiState.update { it.copy(pendingDebitCount = count) }
            }
        }
    }

    fun toggleForumCategoryFollow(category: ForumCategory) {
        viewModelScope.launch {
            notificationCenterRepository.toggleForumCategoryFollow(
                forumId = category.forumId,
                forumName = category.forumName,
                baselineTopics = allForumTopics,
            )
        }
    }

    fun toggleForumThreadFollow(topic: ForumActiveTopic) {
        viewModelScope.launch {
            notificationCenterRepository.toggleForumThreadFollow(
                topic = topic,
                baselineTopics = allForumTopics,
            )
        }
    }

    fun selectForumCategory(categoryKey: String?) {
        _uiState.update { state ->
            state.copy(
                forumFilter = state.forumFilter.copy(selectedCategoryKey = categoryKey?.takeIf { it.isNotBlank() }),
            ).withForumPresentation()
        }
    }

    fun clearForumCategoryFilter() {
        _uiState.update { state ->
            state.copy(
                forumFilter = state.forumFilter.copy(selectedCategoryKey = null),
            ).withForumPresentation()
        }
    }

    fun selectFeed(type: HomeFeedType) {
        hasUserSelectedFeed = true
        if (_uiState.value.selectedFeed == type) {
            if (uiState.value.isOnline) {
                refreshFeed(type)
            }
            return
        }

        _uiState.update { state -> state.copy(selectedFeed = type) }
        viewModelScope.launch {
            preferencesRepository.setSelectedHomeFeed(type)
        }

        if (uiState.value.isOnline) {
            refreshFeed(type)
        }
    }

    /** Asked by the user, who may know better than Android that the network works: it is always tried. */
    fun refreshSelectedFeed() {
        refreshFeed(uiState.value.selectedFeed, userInitiated = true)
    }

    /** Back on screen: a connectivity change missed meanwhile must not leave the offline banner behind. */
    fun recheckConnectivity() {
        val state = uiState.value
        val looksOffline = !state.isOnline || state.debitFeed.notice in OFFLINE_NOTICES || state.forumFeed.notice in OFFLINE_NOTICES
        if (!looksOffline || !connectivityObserver.isCurrentlyOnline()) return

        previousOnline = true
        _uiState.update { it.withConnectivity(online = true) }
        refreshFeed(state.selectedFeed)
        refreshFeed(otherFeedOf(state.selectedFeed), backgroundOnly = true)
    }

    /** A [subdivision] is only kept with its [country]. */
    fun selectDebitZone(country: String?, subdivision: String? = null) {
        visibleDebitLimit = LATEST_DEBITS_PAGE_SIZE
        val selectedCountry = country?.takeIf { it.isNotBlank() }
        _uiState.update { state ->
            state.copy(
                debitGeoFilter = state.debitGeoFilter.copy(
                    selectedCountry = selectedCountry,
                    selectedDepartment = subdivision?.takeIf { it.isNotBlank() && selectedCountry != null },
                ),
            ).withDebitPresentation()
        }
        saveReportZone()
    }

    fun clearDebitGeoFilter() {
        visibleDebitLimit = LATEST_DEBITS_PAGE_SIZE
        _uiState.update { state ->
            state.copy(
                debitGeoFilter = state.debitGeoFilter.copy(
                    selectedCountry = null,
                    selectedDepartment = null,
                ),
            ).withDebitPresentation()
        }
        saveReportZone()
    }

    /** The area is kept: most users look at the reports of the same department every time. */
    private fun saveReportZone() {
        hasUserSelectedZone = true
        val filter = uiState.value.debitGeoFilter
        val zone = filter.selectedCountry?.let { ReportZone(country = it, department = filter.selectedDepartment) }
        viewModelScope.launch { preferencesRepository.setLatestReportsZone(zone) }
    }

    fun loadMoreDebits() {
        if (!uiState.value.debitGeoFilter.canLoadMore) return
        visibleDebitLimit += LATEST_DEBITS_PAGE_SIZE
        _uiState.update { state -> state.withDebitPresentation() }
    }

    private fun restoreHomeState() {
        viewModelScope.launch {
            val restoredSelectedFeed = preferencesRepository.getSelectedHomeFeed() ?: HomeFeedType.DEBITS
            val restoredZone = preferencesRepository.getLatestReportsZone()
            val cachedDebits = debitRepository.getCachedLatestDebits(LATEST_DEBITS_CACHE_LIMIT)
            val cachedTopics = forumRepository.getCachedActiveTopics(ACTIVE_TOPICS_LIMIT)
            val cachedForumCategories = forumRepository.getCachedCategories()
            allLatestDebits = cachedDebits.items
            allForumTopics = cachedTopics.items
            visibleDebitLimit = LATEST_DEBITS_PAGE_SIZE

            _uiState.update { state ->
                state.copy(
                    selectedFeed = if (hasUserSelectedFeed) state.selectedFeed else restoredSelectedFeed,
                    debitFeed = state.debitFeed.copy(
                        items = cachedDebits.items,
                        lastSyncedAtEpochMs = cachedDebits.syncedAtEpochMs,
                        notice = resolvePassiveNotice(
                            items = cachedDebits.items,
                            isOnline = state.isOnline,
                            currentNotice = null,
                        ),
                    ),
                    forumFeed = state.forumFeed.copy(
                        items = cachedTopics.items,
                        lastSyncedAtEpochMs = cachedTopics.syncedAtEpochMs,
                        notice = resolvePassiveNotice(
                            items = cachedTopics.items,
                            isOnline = state.isOnline,
                            currentNotice = null,
                        ),
                    ),
                    forumFilter = state.forumFilter.copy(
                        availableCategories = cachedForumCategories.items,
                    ),
                    debitGeoFilter = if (hasUserSelectedZone || restoredZone == null) {
                        state.debitGeoFilter
                    } else {
                        state.debitGeoFilter.copy(selectedCountry = restoredZone.country, selectedDepartment = restoredZone.department)
                    },
                ).withDebitPresentation().withForumPresentation()
            }

            if (connectivityObserver.isCurrentlyOnline()) {
                val selectedFeed = uiState.value.selectedFeed
                refreshFeed(selectedFeed)
                refreshFeed(otherFeedOf(selectedFeed), backgroundOnly = true)
            }
        }
    }

    private fun observeSearchCatalog() {
        viewModelScope.launch {
            canyonRepository.observeSearchCatalog().collect { catalog ->
                searchCatalog = catalog
                _uiState.update { state ->
                    state.copy(
                        isLocalCanyonCatalogLoaded = catalog.isNotEmpty(),
                        localCanyonIds = catalog.mapTo(mutableSetOf()) { it.id },
                        canyonPlaces = canyonPlacesOf(catalog),
                    ).withDebitPresentation()
                }
            }
        }
    }

    private fun observeConnectivity() {
        viewModelScope.launch {
            connectivityObserver.observe().collect(::onConnectivityChanged)
        }
    }

    private fun onConnectivityChanged(online: Boolean) {
        val shouldRefresh = previousOnline == false && online
        previousOnline = online

        _uiState.update { state -> state.withConnectivity(online) }

        if (shouldRefresh) {
            val selectedFeed = uiState.value.selectedFeed
            refreshFeed(selectedFeed)
            refreshFeed(otherFeedOf(selectedFeed), backgroundOnly = true)
        }
    }

    private fun observeTrackedForumCategories() {
        viewModelScope.launch {
            notificationCenterRepository.observeState().collect { state ->
                _uiState.update {
                    it.copy(
                        followedForumCategoryKeys = state.followedForumCategories.mapTo(mutableSetOf()) { category -> category.key },
                        followedForumThreadIds = state.followedForumThreads.mapTo(mutableSetOf()) { thread -> thread.topicId },
                    ).withForumPresentation()
                }
            }
        }
    }

    /**
     * Without [userInitiated], a device Android reports offline is not even tried. Only the feed's notice
     * says so: [HomeUiState.isOnline] follows the connectivity flow, which a one-off check must not
     * override, since nothing would bring it back.
     */
    private fun refreshFeed(feedType: HomeFeedType, backgroundOnly: Boolean = false, userInitiated: Boolean = false) {
        if (!userInitiated && !connectivityObserver.isCurrentlyOnline()) {
            markFeedOffline(feedType)
            return
        }
        when (feedType) {
            HomeFeedType.DEBITS -> refreshDebits(backgroundOnly)
            HomeFeedType.FORUM -> refreshForumTopics(backgroundOnly)
        }
    }

    private fun markFeedOffline(feedType: HomeFeedType) {
        _uiState.update { state ->
            when (feedType) {
                HomeFeedType.DEBITS -> state.copy(debitFeed = state.debitFeed.offline())
                HomeFeedType.FORUM -> state.copy(forumFeed = state.forumFeed.offline())
            }
        }
    }

    private fun refreshDebits(backgroundOnly: Boolean) {
        latestDebitsJob?.cancel()
        latestDebitsJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    debitFeed = state.debitFeed.copy(
                        isLoading = !backgroundOnly || state.selectedFeed == HomeFeedType.DEBITS,
                    ),
                )
            }

            debitRepository.refreshLatestDebits(LATEST_DEBITS_CACHE_LIMIT).fold(
                onSuccess = { cached ->
                    allLatestDebits = cached.items
                    visibleDebitLimit = LATEST_DEBITS_PAGE_SIZE
                    // The site answered: whatever Android last said, the device is online. The other feed keeps its
                    // notice until its own refresh.
                    _uiState.update { state ->
                        state.copy(
                            isOnline = true,
                            debitFeed = state.debitFeed.refreshed(cached.items, cached.syncedAtEpochMs),
                        ).withDebitPresentation()
                    }
                },
                onFailure = { throwable ->
                    _uiState.update { state -> state.copy(debitFeed = state.debitFeed.failed(throwable, state.isOnline)) }
                },
            )
        }
    }

    private fun refreshForumTopics(backgroundOnly: Boolean) {
        activeTopicsJob?.cancel()
        activeTopicsJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    forumFeed = state.forumFeed.copy(
                        isLoading = !backgroundOnly || state.selectedFeed == HomeFeedType.FORUM,
                    ),
                )
            }

            forumRepository.refreshActiveTopics(ACTIVE_TOPICS_LIMIT).fold(
                onSuccess = { cached ->
                    allForumTopics = cached.items
                    _uiState.update { state ->
                        state.copy(
                            isOnline = true,
                            forumFeed = state.forumFeed.refreshed(cached.items, cached.syncedAtEpochMs),
                        ).withForumPresentation()
                    }
                    refreshForumCategoriesInBackground()
                },
                onFailure = { throwable ->
                    _uiState.update { state -> state.copy(forumFeed = state.forumFeed.failed(throwable, state.isOnline)) }
                },
            )
        }
    }

    private fun otherFeedOf(type: HomeFeedType): HomeFeedType = when (type) {
        HomeFeedType.DEBITS -> HomeFeedType.FORUM
        HomeFeedType.FORUM -> HomeFeedType.DEBITS
    }

    private fun refreshForumCategoriesInBackground() {
        viewModelScope.launch {
            forumRepository.refreshCategories().onSuccess { cached ->
                _uiState.update { state ->
                    state.copy(
                        forumFilter = state.forumFilter.copy(
                            availableCategories = cached.items,
                        ),
                    ).withForumPresentation()
                }
            }
        }
    }

    private fun HomeUiState.withDebitPresentation(): HomeUiState {
        val presentation = buildDebitPresentation(
            allDebits = allLatestDebits,
            catalog = searchCatalog,
            filter = debitGeoFilter,
            visibleLimit = visibleDebitLimit,
        )
        return copy(
            debitFeed = debitFeed.copy(items = presentation.visibleItems),
            debitGeoFilter = debitGeoFilter.copy(
                countries = presentation.countries,
                totalCount = allLatestDebits.size,
                filteredCount = presentation.filteredCount,
                canLoadMore = presentation.canLoadMore,
            ),
        )
    }

    private fun HomeUiState.withForumPresentation(): HomeUiState {
        val presentation = buildForumPresentation(allForumTopics, forumFilter.selectedCategoryKey)
        return copy(
            forumFeed = forumFeed.copy(items = presentation.visibleTopics),
            forumFilter = forumFilter.copy(
                topicCounts = presentation.topicCounts,
                totalTopicCount = presentation.totalTopicCount,
            ),
        )
    }
}

private const val LATEST_DEBITS_PAGE_SIZE = 20
private const val LATEST_DEBITS_CACHE_LIMIT = Int.MAX_VALUE
private const val ACTIVE_TOPICS_LIMIT = 12
private const val UPCOMING_OUTINGS_SHOWN = 3

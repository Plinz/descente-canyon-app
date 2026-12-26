package fr.descentecanyon.app.ui.outing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.usecase.EndOutingUseCase
import kotlinx.coroutines.launch
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.LogbookStats
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.agenda
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.FavoritesRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.PlaceRepository
import fr.descentecanyon.app.domain.repository.RecentCanyonsRepository
import fr.descentecanyon.app.domain.repository.StayRepository
import fr.descentecanyon.app.domain.usecase.ObserveCanyonZonesUseCase
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class OutingsUiState(
    val isLoading: Boolean = true,
    val underway: PlannedOuting? = null,
    /** Outside the stays shown: those are in their stay. */
    val upcoming: List<PlannedOuting> = emptyList(),
    /** The stays still to come or under way. */
    val stays: List<StaySummary> = emptyList(),
    /** The stays over, last one first. */
    val pastStays: List<StaySummary> = emptyList(),
    /** The logbook: what was done, the last outings first. */
    val logbookStats: LogbookStats = LogbookStats(0, 0, 0),
    /** The outings of the last days with no flow report, the last ones first. */
    val awaitingReport: List<AwaitingReport> = emptyList(),
    val recentEntries: List<LogbookEntry> = emptyList(),
    /** The zone of each canyon of the outings, where their hours are told. */
    val zones: Map<Int, ZoneId> = emptyMap(),
) {
    val isEmpty: Boolean get() = underway == null && upcoming.isEmpty() && stays.isEmpty()
}

/** An outing of the last days to report on; [outingId] when it was planned and nobody said it took place. */
data class AwaitingReport(val canyonId: Int, val canyonName: String, val date: LocalDate, val outingId: Long? = null)

/** Canyons offered when nothing is planned: the favourites, or else the canyons looked at last. */
data class OutingSuggestions(val canyons: List<CanyonSummary> = emptyList(), val fromFavorites: Boolean = false)

/** The outing under way first, the outings to come, the stays with theirs, then the stays over. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OutingsViewModel @Inject constructor(
    private val outingRepository: OutingRepository,
    private val endOutingUseCase: EndOutingUseCase,
    stayRepository: StayRepository,
    placeRepository: PlaceRepository,
    logbookRepository: LogbookRepository,
    favoritesRepository: FavoritesRepository,
    recentCanyonsRepository: RecentCanyonsRepository,
    canyonRepository: CanyonRepository,
    clock: Clock,
) : ViewModel() {

    private val zones = outingRepository.observeAll()
        .map { outings -> outings.flatMap { it.canyonIds }.toSet() }
        .distinctUntilChanged()
        .flatMapLatest { ids -> ObserveCanyonZonesUseCase(canyonRepository)(ids) }

    /** Outings move from planned to under way with the time. */
    val uiState: StateFlow<OutingsUiState> = combine(
        outingRepository.observeAll().agenda(clock),
        stayRepository.observeAll(),
        placeRepository.observeAll(),
        logbookRepository.observeAll(),
        combine(zones, outingRepository.observeUnconfirmed(), ::Pair),
    ) { agenda, stays, places, logbook, (zones, unconfirmed) ->
        val today = LocalDate.now(clock)
        val (over, shown) = stays.partition { it.isOver(today) }
        val all = listOfNotNull(agenda.underway) + agenda.upcoming
        fun summary(stay: Stay) = StaySummary(
            stay = stay,
            place = places.firstOrNull { it.id == stay.placeId },
            outings = all.count(stay::includes),
            done = logbook.count { stay.covers(it.date) },
        )
        OutingsUiState(
            isLoading = false,
            underway = agenda.underway,
            upcoming = agenda.upcoming.filterNot { outing -> shown.any { it.includes(outing) } },
            stays = shown.map(::summary),
            pastStays = over.sortedByDescending { it.end }.map(::summary),
            logbookStats = LogbookStats.of(logbook, today),
            // The canyons descended last, each once with its last descent.
            awaitingReport = (
                unconfirmed.filterNot { AppCanyons.isAppCanyon(it.canyonId) }
                    .map { AwaitingReport(it.canyonId, it.canyonName, it.dayIn(clock.zone), it.id) } +
                    logbook.filter { it.awaitsFlowReport(today) && !it.date.isBefore(today.minusDays(AWAITING_DAYS)) }
                        .map { AwaitingReport(it.canyonId, it.canyonName, it.date) }
                ).sortedByDescending { it.date }.distinctBy { it.canyonId to it.date }.take(MAX_AWAITING),
            recentEntries = logbook.sortedByDescending { it.date }.distinctBy { it.canyonId }.take(RECENT_ENTRIES),
            zones = zones,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OutingsUiState())

    /** A canyon closed to canyoning is not offered. */
    val suggestions: StateFlow<OutingSuggestions> = combine(
        favoritesRepository.getFavorites(),
        recentCanyonsRepository.observeRecentCanyons(SUGGESTIONS * 2),
    ) { favorites, recents ->
        val open = favorites.filterNot { it.isForbidden }
        if (open.isNotEmpty()) {
            OutingSuggestions(open.take(SUGGESTIONS), fromFavorites = true)
        } else {
            OutingSuggestions(recents.filterNot { it.isForbidden }.take(SUGGESTIONS))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OutingSuggestions())

    fun markDone(outingId: Long) {
        viewModelScope.launch { endOutingUseCase(outingId) }
    }

    fun markNotDone(outingId: Long) {
        viewModelScope.launch { outingRepository.delete(outingId) }
    }

    private companion object {
        const val AWAITING_DAYS = 7L
        const val MAX_AWAITING = 3
        const val STOP_TIMEOUT_MS = 5_000L
        const val RECENT_ENTRIES = 3
        const val SUGGESTIONS = 3
    }
}

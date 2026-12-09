package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.LogbookStats
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.agenda
import fr.descentecanyon.app.domain.model.zoneIn
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.FavoritesRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.PlaceRepository
import fr.descentecanyon.app.domain.repository.RecentCanyonsRepository
import fr.descentecanyon.app.domain.repository.StayRepository
import fr.descentecanyon.app.domain.usecase.ObserveCanyonZonesUseCase
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.rememberLogbookDateFormatter
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.DcOutdoorActionCard
import fr.descentecanyon.app.ui.design.DcSectionHeader
import fr.descentecanyon.app.ui.design.DcTabHeader
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.design.rememberDcScreenHorizontalPadding
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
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
    val recentEntries: List<LogbookEntry> = emptyList(),
    /** The zone of each canyon of the outings, where their hours are told. */
    val zones: Map<Int, ZoneId> = emptyMap(),
) {
    val isEmpty: Boolean get() = underway == null && upcoming.isEmpty() && stays.isEmpty()
}

/** Canyons offered when nothing is planned: the favourites, or else the canyons looked at last. */
data class OutingSuggestions(val canyons: List<CanyonSummary> = emptyList(), val fromFavorites: Boolean = false)

/** The outing under way first, the outings to come, the stays with theirs, then the stays over. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OutingsViewModel @Inject constructor(
    outingRepository: OutingRepository,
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
        zones,
    ) { agenda, stays, places, logbook, zones ->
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

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val RECENT_ENTRIES = 3
        const val SUGGESTIONS = 3
    }
}

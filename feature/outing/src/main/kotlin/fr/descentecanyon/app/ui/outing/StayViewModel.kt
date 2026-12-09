package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyWeather
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.SharedContent
import fr.descentecanyon.app.domain.model.SharedNextCanyon
import fr.descentecanyon.app.domain.model.SharedOuting
import fr.descentecanyon.app.domain.model.SharedOutingSummary
import fr.descentecanyon.app.domain.model.SharedPlace
import fr.descentecanyon.app.domain.model.SharedStay
import fr.descentecanyon.app.domain.model.SharedTiming
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.SunCalculator
import fr.descentecanyon.app.domain.model.WeatherCondition
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.repository.OutingPreferencesRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.PlaceRepository
import fr.descentecanyon.app.domain.repository.ShareRepository
import fr.descentecanyon.app.domain.repository.StayRepository
import fr.descentecanyon.app.domain.usecase.GetPersonalPaceUseCase
import fr.descentecanyon.app.domain.usecase.GetPlaceWeatherUseCase
import fr.descentecanyon.app.domain.usecase.ObserveCanyonZonesUseCase
import fr.descentecanyon.app.ui.common.shareText
import fr.descentecanyon.app.ui.components.CompactAppBar
import fr.descentecanyon.app.ui.components.debitLevelColor
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.longDayLabel
import fr.descentecanyon.app.ui.components.relativeDayPhrase
import fr.descentecanyon.app.ui.components.shortDayLabel
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.DcEmptyState
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.rememberDcContentWidth
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A day of the stay: the weather at the place, the outings planned and the canyons done. */
data class StayDay(
    val date: LocalDate,
    val weather: DailyWeather? = null,
    val outings: List<PlannedOuting> = emptyList(),
    /** Back from these canyons on that day (the logbook). */
    val done: List<LogbookEntry> = emptyList(),
    /** Beyond the forecast yet: the day its forecast comes. */
    val forecastFrom: LocalDate? = null,
)

/** What to look at before keeping an outing of the stay. */
data class StayOutingSignals(
    /** At worst back at the car after the sunset, or too close to it. */
    val endsAtNight: Boolean = false,
    val lastReport: Debit? = null,
    /** The canyon's zone, where the hours of the outing are told; null: not known, the phone's. */
    val zone: ZoneId? = null,
)

/** Why the days the forecast covers show no weather. */
enum class StayWeatherProblem {
    OFFLINE,
    FAILED,
}

/** Sharing a stay by its link. */
data class StayShareState(
    val available: Boolean = false,
    val isSharing: Boolean = false,
    val url: String? = null,
    val failed: Boolean = false,
)

data class StayUiState(
    val isLoading: Boolean = true,
    val stay: Stay? = null,
    val place: Place? = null,
    val today: LocalDate,
    val days: List<StayDay> = emptyList(),
    /** The canyons done on the days of the stay before today. */
    val done: List<LogbookEntry> = emptyList(),
    /** By outing id. */
    val signals: Map<Long, StayOutingSignals> = emptyMap(),
    /** The outing of the stay under way: the group is out, it is not changed from here. */
    val underwayId: Long? = null,
    val isLoadingWeather: Boolean = false,
    val weatherProblem: StayWeatherProblem? = null,
    /** The stay is gone (deleted here or with its place): the screen closes. */
    val isGone: Boolean = false,
)

/**
 * The days of a stay still to come, each with the weather at the place (the canyons around share it),
 * its outings and what to watch on them; a day without one offers to choose a canyon. The canyons
 * already done during the stay come from the logbook.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StayViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val stayRepository: StayRepository,
    placeRepository: PlaceRepository,
    private val outingRepository: OutingRepository,
    logbookRepository: LogbookRepository,
    canyonRepository: CanyonRepository,
    debitRepository: DebitRepository,
    private val getPlaceWeatherUseCase: GetPlaceWeatherUseCase,
    private val connectivityObserver: ConnectivityObserver,
    private val shareRepository: ShareRepository,
    private val outingPreferencesRepository: OutingPreferencesRepository,
    private val getPersonalPaceUseCase: GetPersonalPaceUseCase,
    private val clock: Clock,
) : ViewModel() {

    private val stayId: Long = savedStateHandle["stayId"] ?: 0L
    private val weather = MutableStateFlow(WeatherState())

    private val stay = stayRepository.observeAll().map { stays -> stays.firstOrNull { it.id == stayId } }.distinctUntilChanged()
    private val place = combine(stay, placeRepository.observeAll()) { stay, places -> places.firstOrNull { it.id == stay?.placeId } }
        .distinctUntilChanged()
    private val outings = combine(stay, outingRepository.observeAll()) { stay, outings ->
        stay?.let { outings.filter(it::includes) }.orEmpty()
    }.distinctUntilChanged()
    private val canyonIds = outings.map { list -> list.flatMap { it.canyonIds }.toSet() }.distinctUntilChanged()

    /** Where each canyon of the stay starts, for its sunset: the point the plan computes it at. */
    private val positions = canyonIds.mapLatest { ids ->
        ids.mapNotNull { id ->
            val points = canyonRepository.getCanyonPreview(id).getOrNull()?.geoPoints.orEmpty()
            val point = points.firstOrNull { it.type == GeoPointType.PARKING_AMONT }
                ?: points.firstOrNull { it.type == GeoPointType.ENTREE }
                ?: points.firstOrNull()
                ?: return@mapNotNull null
            id to (point.latitude to point.longitude)
        }.toMap()
    }
    private val reports = canyonIds.flatMapLatest { ids ->
        if (ids.isEmpty()) flowOf(emptyMap()) else debitRepository.observeLatestKnownDebits(ids)
    }
    private val zones = canyonIds.flatMapLatest { ids -> ObserveCanyonZonesUseCase(canyonRepository)(ids) }
    private val signals = combine(outings, positions, reports, zones) { outings, positions, reports, zones ->
        outings.associate { outing ->
            // The group ends in the last canyon of a chain: its sunset counts.
            outing.id to StayOutingSignals(
                endsAtNight = endsAtNight(outing, positions[outing.canyonIds.last()] ?: positions[outing.canyonId]),
                lastReport = reports[outing.canyonId],
                zone = zones[outing.canyonId],
            )
        }
    }

    val uiState: StateFlow<StayUiState> = combine(
        combine(stay, place, ::Pair),
        outings,
        logbookRepository.observeAll(),
        signals,
        weather,
    ) { (stay, place), outings, logbook, signals, weather ->
        val today = LocalDate.now(clock)
        if (stay == null) return@combine StayUiState(isLoading = false, today = today, isGone = true)
        // An older forecast no longer tells the day: none rather than a stale storm or sun.
        val fresh = weather.forecast?.takeIf { it.isFresh(clock.instant()) }
        val forecast = fresh?.daily?.associateBy { it.date }.orEmpty()
        val lastForecastDay = today.plusDays(CanyonWeather.FORECAST_DAYS - 1L)
        val ofStay = logbook.filter { stay.covers(it.date) }
        val days = stay.daysFrom(today).map { day ->
            StayDay(
                date = day,
                weather = forecast[day],
                outings = outings.filter { it.dayIn(clock.zone) == day },
                done = ofStay.filter { it.date == day },
                forecastFrom = day.minusDays(CanyonWeather.FORECAST_DAYS - 1L).takeIf { day.isAfter(lastForecastDay) },
            )
        }
        StayUiState(
            isLoading = false,
            stay = stay,
            place = place,
            today = today,
            days = days,
            done = ofStay.filter { it.date.isBefore(today) }.sortedBy { it.date },
            signals = signals,
            underwayId = outings.firstOrNull { it.isUnderway(clock.instant()) }?.id,
            isLoadingWeather = weather.isLoading,
            // Only while some days could have their forecast.
            weatherProblem = weather.problem?.takeIf { fresh == null && days.any { it.forecastFrom == null } },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), StayUiState(today = LocalDate.now(clock)))

    init {
        viewModelScope.launch {
            // A stay over has no day left to forecast.
            combine(stay, place) { stay, place -> place?.takeIf { stay != null && !stay.isOver(LocalDate.now(clock)) } }
                .filterNotNull()
                .map { it.copy(lastUsedAt = 0) }
                .distinctUntilChanged()
                .collect(::loadWeather)
        }
    }

    private val share = MutableStateFlow(StayShareState())

    /** Sharing the stay: offered when the server makes short links; the link made, or the failure. */
    val shareState: StateFlow<StayShareState> = combine(share, shareRepository.observeAvailable()) { state, available ->
        state.copy(available = available)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), StayShareState())

    /**
     * The stay as a link: its place, its days and its outings with this phone's timing; each person
     * adds the stay, then the outings of the days they come.
     */
    fun shareStay() {
        if (share.value.isSharing) return
        share.update { it.copy(isSharing = true, failed = false) }
        viewModelScope.launch {
            val current = uiState.first { !it.isLoading }
            val stay = current.stay
            val place = current.place
            val url = if (stay != null && place != null) {
                val settings = outingPreferencesRepository.observeSettings().first()
                val pace = getPersonalPaceUseCase()?.takeIf { settings.usePersonalPace }
                val outings = outingRepository.observeAll().first().filter(stay::includes)
                    .mapNotNull { it.toSharedInStay(stay, SharedTiming(settings, pace?.ratio)) }
                val shared = SharedStay(SharedPlace(place.name, place.latitude, place.longitude), stay.start, stay.end, outings)
                shareRepository.publish(SharedContent.Stay(shared)).getOrNull()?.url
            } else {
                null
            }
            share.update { it.copy(isSharing = false, url = url, failed = url == null) }
        }
    }

    fun shareHandled() = share.update { it.copy(url = null, failed = false) }

    /** An outing of the stay as its link carries it: the team meets at the stay's place when it leaves from there. */
    private fun PlannedOuting.toSharedInStay(stay: Stay, timing: SharedTiming): SharedOuting? {
        val choices = choices ?: return null
        val zone = clock.zone
        return SharedOuting(
            canyonId = canyonId,
            next = choices.nextCanyons.map { SharedNextCanyon(it.canyonId, it.name, it.link, it.adjustments) },
            date = choices.date,
            anchorTime = choices.anchorTime,
            meetAtPlace = choices.anchor == OutingAnchor.LEAVE_PLACE && choices.placeId == stay.placeId,
            groupSize = choices.groupSize,
            groupLevel = choices.groupLevel,
            withShuttle = choices.withShuttle,
            adjustments = choices.adjustments,
            timing = choices.timing ?: timing,
            note = choices.note.trim().take(SharedOuting.MAX_NOTE),
            summary = SharedOutingSummary(
                names = listOf(canyonName) + choices.nextCanyons.map { it.name },
                meet = choices.anchorTime,
                walk = start.atZone(zone).toLocalTime(),
                back = expectedBack.atZone(zone).toLocalTime(),
                backLatest = latestBack.atZone(zone).toLocalTime(),
            ),
        )
    }

    fun delete() {
        viewModelScope.launch { stayRepository.delete(stayId) }
    }

    /** Takes the canyon off its day, which offers to choose one again; the outing under way stays. */
    fun removeOuting(outing: PlannedOuting) {
        if (outing.id == uiState.value.underwayId) return
        viewModelScope.launch { outingRepository.delete(outing.id) }
    }

    /** The canyon just taken off comes back, as it was. */
    fun restoreOuting(outing: PlannedOuting) {
        viewModelScope.launch { outingRepository.save(outing) }
    }

    /** The forecast kept on the device first, when still fresh, then downloaded. */
    private suspend fun loadWeather(place: Place) {
        val cached = getPlaceWeatherUseCase.cached(place)?.takeIf { it.isFresh(clock.instant()) }
        if (!connectivityObserver.isCurrentlyOnline()) {
            weather.value = WeatherState(cached, problem = StayWeatherProblem.OFFLINE)
            return
        }
        weather.value = WeatherState(cached, isLoading = true)
        val downloaded = getPlaceWeatherUseCase(place).getOrNull()
        weather.value = WeatherState(downloaded ?: cached, problem = StayWeatherProblem.FAILED.takeIf { downloaded == null })
    }

    /** By the sunset at the canyon on the day of the outing, computed on the device. */
    private fun endsAtNight(outing: PlannedOuting, position: Pair<Double, Double>?): Boolean {
        val (latitude, longitude) = position ?: return false
        val day = outing.dayIn(clock.zone)
        val sunset = SunCalculator.sunTimes(day, latitude, longitude, clock.zone).sunset ?: return false
        return DaylightCheck.endsTooLate(day, outing.latestBack.atZone(clock.zone).toLocalDateTime(), sunset)
    }

    private data class WeatherState(
        val forecast: CanyonWeather? = null,
        val isLoading: Boolean = false,
        val problem: StayWeatherProblem? = null,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

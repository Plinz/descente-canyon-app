package fr.descentecanyon.app.ui.outing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.error.suspendRunCatching
import fr.descentecanyon.app.domain.model.AppLinks
import fr.descentecanyon.app.domain.model.CanyonChain
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonDuration
import fr.descentecanyon.app.domain.model.CanyonLink
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.CanyonTimeZone
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DailyWeather
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.EmergencyNumber
import fr.descentecanyon.app.domain.model.EmergencyNumbers
import fr.descentecanyon.app.domain.model.GearContext
import fr.descentecanyon.app.domain.model.GearGroup
import fr.descentecanyon.app.domain.model.GearItem
import fr.descentecanyon.app.domain.model.GearKey
import fr.descentecanyon.app.domain.model.GearListSettings
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.domain.model.MessageSection
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.NextCanyonInput
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingLink
import fr.descentecanyon.app.domain.model.OutingPace
import fr.descentecanyon.app.domain.model.OutingPhase
import fr.descentecanyon.app.domain.model.OutingSchedule
import fr.descentecanyon.app.domain.model.OutingScheduleInput
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.PersonalPace
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.ShareCodec
import fr.descentecanyon.app.domain.model.SharedContent
import fr.descentecanyon.app.domain.model.SharedOuting
import fr.descentecanyon.app.domain.model.SharedPlace
import fr.descentecanyon.app.domain.model.Shuttle
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.SunCalculator
import fr.descentecanyon.app.domain.model.agenda
import fr.descentecanyon.app.domain.model.defaultFor
import fr.descentecanyon.app.domain.model.gearChecklist
import fr.descentecanyon.app.domain.model.haversineKm
import fr.descentecanyon.app.domain.model.meetingParking
import fr.descentecanyon.app.domain.model.normalizeForSearch
import fr.descentecanyon.app.domain.model.placeOnNewDate
import fr.descentecanyon.app.domain.repository.CanyonNotesRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import fr.descentecanyon.app.domain.repository.DriveTimeRepository
import fr.descentecanyon.app.domain.repository.OutingPreferencesRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.PlaceRepository
import fr.descentecanyon.app.domain.repository.SeasonalityRepository
import fr.descentecanyon.app.domain.repository.ShareRepository
import fr.descentecanyon.app.domain.repository.StayRepository
import fr.descentecanyon.app.domain.usecase.EndOutingUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonDebitPredictionsUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonPreviewUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonWeatherUseCase
import fr.descentecanyon.app.domain.usecase.GetDriveTimeUseCase
import fr.descentecanyon.app.domain.usecase.GetPersonalPaceUseCase
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The drive time known for a place and a parking. */
data class DriveState(val placeId: Long, val destination: GeoPoint, val time: DriveTime)

/** A canyon after the first one of the outing, with what the plan knows of it. */
data class NextCanyonState(
    val canyon: NextCanyon,
    /** Null while loading, or when the canyon is no longer in the catalog. */
    val detail: CanyonDetail? = null,
    /** By car: the drive from the parking of the canyon before, estimated. */
    val drive: DriveTime? = null,
    /** What the topos say of going from the canyon before to this one, when reviewed. */
    val chain: CanyonChain? = null,
)

/**
 * A canyon that can follow the last one of the outing; [distanceKm] in a straight line from it, [chain]
 * what the topos say of going from the last one to it.
 */
data class CanyonCandidate(val id: Int, val name: String, val cotation: String, val distanceKm: Double?, val chain: CanyonChain? = null)

/** The canyons offered to follow the last one: those around it, or those matching the name typed. */
data class CanyonPickerState(val query: String = "", val candidates: List<CanyonCandidate> = emptyList(), val isLoading: Boolean = true)

/** Where the outing on screen stands, which decides the main action of the screen. */
enum class OutingStage {
    /** Not planned: the times are only computed, nothing is kept until the user confirms the outing. */
    NEW,

    /** Planned and followed: notifications from the departure, reminder at the return. */
    PLANNED,

    /** Planned and under way. */
    UNDERWAY,
}

data class OutingPlanUiState(
    val canyon: CanyonDetail? = null,
    val isLoading: Boolean = true,
    val choices: OutingChoices,
    val today: LocalDate,
    /**
     * The canyon's time zone: the times of the plan are its hours, like the sunset they are compared
     * with (a canyon of La Réunion prepared from Lyon), else the phone's.
     */
    val zone: ZoneId = ZoneId.systemDefault(),
    /** Whether the day is in the usual season of the canyon, from the months of its flow reports. */
    val season: SeasonCheck = SeasonCheck.Unknown,
    val settings: OutingSettings = OutingSettings.DEFAULT,
    val pace: OutingPace,
    val personalPace: PersonalPace? = null,
    val places: List<Place> = emptyList(),
    /** The starting place chosen, if any. */
    val place: Place? = null,
    val drive: DriveTime? = null,
    /** The sheet asks for a shuttle of this length. */
    val sheetShuttle: Shuttle? = null,
    val withShuttle: Boolean = false,
    /** Where the cars go: the meeting point. */
    val meetingParking: GeoPoint? = null,
    val approach: CanyonDuration = CanyonDuration.Unknown,
    val descent: CanyonDuration = CanyonDuration.Unknown,
    val back: CanyonDuration = CanyonDuration.Unknown,
    val schedule: OutingSchedule? = null,
    val sunset: LocalTime? = null,
    val daylight: DaylightCheck = DaylightCheck.Unknown,
    /** Forecast of the chosen day, when the forecast covers it. */
    val dayWeather: DailyWeather? = null,
    val estimate: DailyDebitPrediction? = null,
    val lastReport: Debit? = null,
    val emergencyNumbers: List<EmergencyNumber> = listOf(EmergencyNumbers.EUROPEAN),
    val downstreamParking: GeoPoint? = null,
    val upstreamParking: GeoPoint? = null,
    /** The outing as planned, null while it is not. */
    val savedOuting: PlannedOuting? = null,
    val stage: OutingStage = OutingStage.NEW,
    /** Most likely return to the car. */
    val expectedBack: LocalDateTime? = null,
    /** Return to the car if every step takes long. */
    val latestBack: LocalDateTime? = null,
    val alertAt: LocalDateTime? = null,
    /** The user's memo of the canyon (access, gear, traps): read again while preparing. */
    val memo: String? = null,
    val gearList: GearListSettings = GearListSettings(),
    val gear: List<GearItem> = emptyList(),
    val messageSections: Map<MessageAudience, Set<MessageSection>> = MessageAudience.entries.associateWith { it.defaultSections },
    /** The relative was sent another alert time than the one planned now. */
    val alertChangedSinceInformed: Boolean = false,
    /** A canyon given to a day of a stay just planned the outing: the screen asks for notifications and says so. */
    val addedToStay: Boolean = false,
    /** The canyons after the first one, in their order. */
    val nextCanyons: List<NextCanyonState> = emptyList(),
    /** The person deleted the outing from this screen: it closes. */
    val deleted: Boolean = false,
    /** A link of the outing is being made, for this use. */
    val preparingLink: LinkUse? = null,
    /** A link made, waiting for the screen to use it. */
    val preparedLink: PreparedLink? = null,
    /** The outing was added from someone's link who changed it since: the new version, to apply. */
    val linkUpdate: LinkUpdate? = null,
    /** Just added from someone's link: the screen says so and asks for the permissions of the reminders. */
    val addedFromLink: Boolean = false,
    /** This phone sent the outing's link, and the outing changed since: the link shows the old plan. */
    val ownLinkOutdated: Boolean = false,
) {
    /** "Pissarde (partie amont) + Pissarde (partie aval)". */
    val title: String?
        get() = canyon?.canyon?.nom?.let { first -> (listOf(first) + nextCanyons.map { it.canyon.name }).joinToString(" + ") }

    /** Another canyon can follow the last one. */
    val canAddCanyon: Boolean get() = nextCanyons.size + 1 < OutingChoices.MAX_CANYONS

    val withBeginners: Boolean get() = choices.groupLevel != GroupLevel.AUTONOMOUS

    /** The times can be computed: the canyon loaded and, from a place, a first drive time read. */
    val isPlanReady: Boolean get() = schedule != null && (place == null || meetingParking == null || drive != null)
}

/**
 * Plans an outing from the durations of the sheet stretched for the group: the whole day from the
 * starting place, daylight left, conditions of the day, gear, messages for a relative, the team or
 * beginners, and the follow-up of the outing. Nothing is kept until the user confirms the outing;
 * once planned, every change is kept at once. Works offline from the catalog, the last forecast
 * downloaded, a sunset computed on the device and an estimated drive.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OutingPlanViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getCanyonPreviewUseCase: GetCanyonPreviewUseCase,
    private val canyonRepository: CanyonRepository,
    private val getCanyonWeatherUseCase: GetCanyonWeatherUseCase,
    private val getCanyonDebitPredictionsUseCase: GetCanyonDebitPredictionsUseCase,
    private val debitRepository: DebitRepository,
    private val outingRepository: OutingRepository,
    private val canyonNotesRepository: CanyonNotesRepository,
    private val endOutingUseCase: EndOutingUseCase,
    private val placeRepository: PlaceRepository,
    private val stayRepository: StayRepository,
    private val outingPreferencesRepository: OutingPreferencesRepository,
    private val getPersonalPaceUseCase: GetPersonalPaceUseCase,
    private val getDriveTimeUseCase: GetDriveTimeUseCase,
    private val driveTimeRepository: DriveTimeRepository,
    private val connectivityObserver: ConnectivityObserver,
    private val shareRepository: ShareRepository,
    private val appLinks: AppLinks,
    private val seasonalityRepository: SeasonalityRepository,
    private val clock: Clock,
) : ViewModel() {

    private val canyonId: Int = savedStateHandle["canyonId"] ?: throw IllegalArgumentException("canyonId is required")
    private val requestedOutingId: Long = savedStateHandle["outingId"] ?: 0L
    private val requestedDate: LocalDate? = savedStateHandle.get<String>("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    private val requestedPlaceId: Long = savedStateHandle["placeId"] ?: 0L
    private val requestedStayId: Long = savedStateHandle["stayId"] ?: 0L

    /** An outing from someone's link ([ShareCodec.pack]ed), its short code if any, its version; planned at once when [sharedPlan]. */
    private val sharedPayload: String? = savedStateHandle["sharedPayload"]
    private val sharedCode: String? = savedStateHandle["sharedCode"]
    private val sharedVersion: Int = savedStateHandle["sharedVersion"] ?: 0
    private val sharedPlan: Boolean = savedStateHandle["sharedPlan"] ?: false

    private val choices = MutableStateFlow<OutingChoices?>(null)
    private val sources = MutableStateFlow(Sources())
    private val driveRefresh = MutableStateFlow(0)

    /** One write at a time: a change made during a write sees the id of the outing it created. */
    private val saving = Mutex()

    /** The outing is planned, or about to be: every change is kept at once. */
    private var planned = false

    val uiState: StateFlow<OutingPlanUiState> = combine(choices, sources, ::buildState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, buildState(choices.value, sources.value))

    /** Null while no canyon is being added: the catalog is read only then. */
    private val pickerQuery = MutableStateFlow<String?>(null)

    val canyonPicker: StateFlow<CanyonPickerState> = pickerQuery
        .flatMapLatest { query ->
            if (query == null) {
                flowOf(CanyonPickerState(isLoading = false))
            } else {
                combine(canyonRepository.observeSearchCatalog(), sources.map { it.chains }.distinctUntilChanged()) { catalog, chains ->
                    CanyonPickerState(query, candidates(catalog, query, chains), isLoading = false)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CanyonPickerState())

    init {
        load()
        viewModelScope.launch {
            outingRepository.observeAll().collect { outings ->
                sources.update { it.copy(outings = outings) }
                forgetIfRemoved(outings)
            }
        }
        viewModelScope.launch {
            outingRepository.observeAll().agenda(clock).collect { agenda -> sources.update { it.copy(underwayId = agenda.underway?.id) } }
        }
        viewModelScope.launch { canyonNotesRepository.observeNote(canyonId).collect { memo -> sources.update { it.copy(memo = memo) } } }
        viewModelScope.launch {
            debitRepository.observeLatestKnownDebits(setOf(canyonId)).collect { debits ->
                sources.update { it.copy(lastReport = debits[canyonId]) }
            }
        }
        // The reports kept from the canyon page: the months people go there, offline.
        viewModelScope.launch {
            debitRepository.getDebitsForCanyon(canyonId).collect { result ->
                result.getOrNull()?.let { debits -> sources.update { it.copy(reports = debits) } }
            }
        }
        // Without them (a canyon never opened), the months computed in advance from every report of the site.
        viewModelScope.launch {
            val seasonality = suspendRunCatching { seasonalityRepository.get(canyonId) }.getOrNull()
            sources.update { it.copy(precomputedSeasonality = seasonality) }
        }
        viewModelScope.launch { placeRepository.observeAll().collect { places -> sources.update { it.copy(places = places) } } }
        viewModelScope.launch { stayRepository.observeAll().collect { stays -> sources.update { it.copy(stays = stays) } } }
        viewModelScope.launch { outingPreferencesRepository.observeSettings().collect { s -> sources.update { it.copy(settings = s) } } }
        viewModelScope.launch { outingPreferencesRepository.observeGearList().collect { g -> sources.update { it.copy(gearList = g) } } }
        viewModelScope.launch {
            outingPreferencesRepository.observeMessageSections().collect { s -> sources.update { it.copy(messageSections = s) } }
        }
        viewModelScope.launch { getPersonalPaceUseCase().let { pace -> sources.update { it.copy(personalPace = pace) } } }
        viewModelScope.launch { initChoices() }
        viewModelScope.launch { followDrive() }
        viewModelScope.launch { loadNextCanyons() }
        viewModelScope.launch { followComputedTimes() }
        viewModelScope.launch { checkLinkUpdate() }
    }

    /** Leaving now, already at the parking or about to: today, the time set now; the place follows the day. */
    fun departNow() {
        val now = LocalDateTime.now(localClock()).truncatedTo(ChronoUnit.MINUTES)
        updateChoices { choices -> choices.onDate(now.toLocalDate()).copy(anchorTime = now.toLocalTime()) }
    }

    /** The starting place follows the day while it is the default one: the campsite on the days of a stay, home after. */
    fun selectDate(date: LocalDate) = updateChoices { it.onDate(date) }

    private fun OutingChoices.onDate(date: LocalDate): OutingChoices {
        val current = sources.value
        val placeId = current.places.placeOnNewDate(placeId, this.date, date, current.stays)
        return if (placeId == this.placeId) copy(date = date) else copy(date = date).withPlace(placeId)
    }

    /** The time set is leaving the place when there is one, else arriving at the parking (an outing of 2.7 may differ). */
    fun selectAnchorTime(time: LocalTime) = updateChoices { it.copy(anchorTime = time).withPlace(it.placeId) }

    /** Null: no starting place, the time set is the arrival at the parking. */
    fun selectPlace(placeId: Long?) = updateChoices { it.withPlace(placeId) }

    fun selectGroupSize(size: Int) = updateChoices { it.copy(groupSize = size.coerceIn(OutingSettings.GROUP_SIZE_RANGE)) }

    fun selectGroupLevel(level: GroupLevel) = updateChoices { it.copy(groupLevel = level) }

    fun selectShuttle(withShuttle: Boolean) = updateChoices { it.copy(withShuttle = withShuttle) }

    fun selectAlertMargin(hours: Int) = updateChoices { it.copy(alertMarginHours = hours) }

    /** Lengthens or shortens a step of the [canyon]-th canyon (0: the first) for this outing; 0 minutes brings back the computed time. */
    fun adjustPhase(canyon: Int, phase: OutingPhase, minutes: Int) = updateChoices { choices ->
        fun Map<OutingPhase, Int>.adjusted() = if (minutes == 0) this - phase else this + (phase to minutes)
        if (canyon == 0) {
            choices.copy(adjustments = choices.adjustments.adjusted())
        } else {
            choices.withNextCanyon(canyon - 1) { it.copy(adjustments = it.adjustments.adjusted()) }
        }
    }

    /** Looks for a canyon to follow the last one: around it while [query] is blank, else by name. */
    fun searchCanyons(query: String) {
        pickerQuery.value = query
    }

    fun closeCanyonPicker() {
        pickerQuery.value = null
    }

    /** The canyon comes after the last one as the topos say, else on foot when it is close, else by car. */
    fun addCanyon(candidate: CanyonCandidate) {
        pickerQuery.value = null
        updateChoices { choices ->
            val ids = listOf(canyonId) + choices.nextCanyons.map { it.canyonId }
            if (candidate.id in ids || ids.size >= OutingChoices.MAX_CANYONS) return@updateChoices choices
            val link = CanyonLink.suggested(candidate.chain, candidate.distanceKm)
            choices.copy(nextCanyons = choices.nextCanyons + NextCanyon(candidate.id, candidate.name, link))
        }
    }

    /** [index] counts the canyons after the first one. */
    fun removeCanyon(index: Int) = updateChoices { choices ->
        choices.copy(nextCanyons = choices.nextCanyons.filterIndexed { i, _ -> i != index })
    }

    fun selectLink(index: Int, link: CanyonLink) = updateChoices { choices -> choices.withNextCanyon(index) { it.copy(link = link) } }

    private fun OutingChoices.withNextCanyon(index: Int, change: (NextCanyon) -> NextCanyon) =
        copy(nextCanyons = nextCanyons.mapIndexed { i, canyon -> if (i == index) change(canyon) else canyon })

    /**
     * Around the last canyon of the outing, or matching [query]: first those the topos say follow it
     * ([chains], by the canyon they start from), then the nearest; the canyons of the outing left out.
     */
    private fun candidates(catalog: List<CanyonSearchItem>, query: String, chains: Map<Int, List<CanyonChain>>): List<CanyonCandidate> {
        val ids = listOf(canyonId) + choices.value?.nextCanyons.orEmpty().map { it.canyonId }
        val origin = catalog.firstOrNull { it.id == ids.last() }
        val following = chains[ids.last()].orEmpty().filter { it.link != null }.associateBy { it.toCanyonId }
        val text = query.normalizeForSearch()
        return catalog.asSequence()
            .filter { it.id !in ids }
            .filter { text.isEmpty() || it.normalizedNom.contains(text) || it.normalizedNomComplet.contains(text) }
            .map { item -> CanyonCandidate(item.id, item.nom, item.cotation, origin?.distanceKmTo(item), following[item.id]) }
            .filter { text.isNotEmpty() || it.chain != null || (it.distanceKm != null && it.distanceKm <= NEARBY_KM) }
            .sortedWith(compareBy<CanyonCandidate> { it.chain == null }.thenBy(nullsLast()) { it.distanceKm })
            .take(MAX_CANDIDATES)
            .toList()
    }

    private fun CanyonSearchItem.distanceKmTo(other: CanyonSearchItem): Double? {
        val latitude = representativeLat ?: return null
        val longitude = representativeLng ?: return null
        val otherLatitude = other.representativeLat ?: return null
        val otherLongitude = other.representativeLng ?: return null
        return haversineKm(latitude, longitude, otherLatitude, otherLongitude)
    }

    /** The user's own drive time from the place to the parking, kept for the next outings; null forgets it. */
    fun setManualDrive(minutes: Int?) {
        val state = uiState.value
        val place = state.place ?: return
        val destination = state.meetingParking ?: return
        viewModelScope.launch {
            if (minutes == null) {
                driveTimeRepository.clear(place.id, canyonId)
            } else {
                driveTimeRepository.setManual(place.id, canyonId, destination, minutes.coerceIn(DriveTime.MANUAL_RANGE))
            }
            driveRefresh.update { it + 1 }
        }
    }

    /** Checked items stay with the outing at once: packing happens in several goes. */
    fun toggleGear(id: String) = updateChoices { choices ->
        choices.copy(checkedGear = if (id in choices.checkedGear) choices.checkedGear - id else choices.checkedGear + id)
    }

    fun setNote(note: String) = updateChoices { it.copy(note = note.take(MAX_NOTE_LENGTH)) }

    fun setMeetAtPlace(meetAtPlace: Boolean) = updateChoices { it.copy(meetAtPlace = meetAtPlace) }

    fun hideGear(key: GearKey) = updateGearList { it.copy(hidden = it.hidden + key) }

    fun removeCustomGear(id: String) = updateGearList { list -> list.copy(custom = list.custom.filterNot { it.id == id }) }

    fun addCustomGear(group: GearGroup, label: String) {
        val text = label.trim().takeIf { it.isNotEmpty() } ?: return
        updateGearList { it.copy(custom = it.custom + GearItem.Custom("custom:${UUID.randomUUID()}", group, text)) }
    }

    fun restoreSuggestedGear() = updateGearList { it.copy(hidden = emptySet()) }

    fun saveMessageSections(audience: MessageAudience, sections: Set<MessageSection>) {
        viewModelScope.launch { outingPreferencesRepository.setMessageSections(audience, sections) }
    }

    /** Plans the outing: notifications during the outing, reminder at the return. */
    fun confirm() = plan()

    /**
     * The relative has the alert time now on screen: the plan was sent, or the person confirmed that
     * the message of a new time left. The outing is planned, if it was not.
     */
    fun markRelativeInformed() = plan { it.copy(informedAlertAt = it.alertAt) }

    /**
     * The alert comes [minutes] later: the outing takes longer than planned. A relative informed keeps
     * the time last sent until the person confirms the new message left ([markRelativeInformed]):
     * without signal in the canyon it may not, and the relative would call for help at the old time.
     */
    fun delayAlert(minutes: Int) {
        choices.update { it?.copy(alertDelayMinutes = it.alertDelayMinutes + minutes) }
        persist()
    }

    /** The canyon given to the day of the stay was said planned. */
    fun addedToStayShown() = sources.update { it.copy(addedToStay = false) }

    fun addedFromLinkShown() = sources.update { it.copy(addedFromLink = false) }

    /**
     * Makes the outing's link for [use]: a short link kept by the server (this phone's own link of the
     * outing updated, so those who have it see the new plan), else, offline or without server, a link
     * that carries the outing whole. A QR code always carries it whole: it is read where there is no network.
     */
    fun prepareLink(use: LinkUse) {
        val state = uiState.value
        if (state.preparingLink != null) return
        val shared = state.toSharedOuting(asRoute = use.asRoute) ?: return
        val name = state.canyon?.canyon?.nom.orEmpty()
        sources.update { it.copy(preparingLink = use) }
        viewModelScope.launch {
            val content = SharedContent.Outing(shared)
            val own = choices.value?.link?.takeIf { it.isOwn && !use.asRoute }
            val published = if (use !is LinkUse.Qr && shareRepository.observeAvailable().first()) {
                shareRepository.publish(content, own?.code).getOrNull()
            } else {
                null
            }
            if (published != null && !use.asRoute) {
                updateChoices {
                    it.copy(link = OutingLink(published.code, published.version, isOwn = true, publishedFingerprint = shared.fingerprint()))
                }
            }
            val url = published?.url ?: appLinks.outingInLink(canyonId, name, ShareCodec.pack(shared))
            sources.update { it.copy(preparingLink = null, preparedLink = url?.let { link -> PreparedLink(use, link, published != null) }) }
        }
    }

    /** The screen used the link made. */
    fun linkHandled() = sources.update { it.copy(preparedLink = null) }

    /** Takes the new version of the outing from the link it was added from: this phone's own choices stay. */
    fun applyLinkUpdate() {
        val update = sources.value.linkUpdate ?: return
        sources.update { it.copy(linkUpdate = null) }
        viewModelScope.launch {
            val placeId = update.outing.place?.takeIf { update.outing.meetAtPlace }?.let { importPlace(it) }
            updateChoices { current ->
                val link = update.code?.let { OutingLink(it, update.version, isOwn = false) } ?: current.link
                update.outing.update(current, placeId, link)
            }
        }
    }

    fun dismissLinkUpdate() = sources.update { it.copy(linkUpdate = null) }

    /** Back from the outing: it goes to the logbook and its notifications are cancelled; the plan stays on screen. */
    fun markBack() = forget { id -> endOutingUseCase(id) }

    /** The outing will not happen: it is forgotten, then the screen closes ([OutingPlanUiState.deleted]). */
    fun deleteOuting() = forget(deleted = true) { id -> outingRepository.delete(id) }

    private fun forget(deleted: Boolean = false, remove: suspend (Long) -> Unit) {
        planned = false
        viewModelScope.launch {
            saving.withLock {
                // Gone already (ended or deleted elsewhere): nothing to remove, the screen still closes when asked.
                sources.value.saved?.id?.let { id ->
                    remove(id)
                    choices.update { it?.copy(alertDelayMinutes = 0, checkedGear = emptySet()) }
                }
                // Only once it is out of the database: closed earlier, the screen would cancel the removal with its scope.
                sources.update { it.copy(saved = null, deleted = it.deleted || deleted) }
            }
        }
    }

    /** Plans the outing on screen, if it was not, with [change] applied (relative informed). */
    private fun plan(change: (PlannedOuting) -> PlannedOuting = { it }) {
        planned = true
        persist(change)
    }

    /**
     * Keeps the planned outing as on screen, with [change] applied to what was kept (relative
     * informed). A change of the plan moves its times, so its notifications follow.
     */
    private fun persist(change: (PlannedOuting) -> PlannedOuting = { it }) {
        if (!planned) return
        viewModelScope.launch {
            saving.withLock {
                val current = sources.value
                // From the sources: the derived state may not reflect a choice made just before.
                val state = buildState(choices.value, current)
                val computed = state.toPlannedOuting() ?: return@withLock
                val saved = current.saved
                val stayId = (saved?.stayId ?: requestedStayId.takeIf { it > 0 })
                    ?.takeIf { id -> current.stays.firstOrNull { it.id == id }?.covers(state.choices.date) != false }
                // Removed meanwhile ("I'm back", deleted): not planned again.
                if (!planned) return@withLock
                val outing = change(computed.copy(id = saved?.id ?: 0, informedAlertAt = saved?.informedAlertAt, stayId = stayId))
                if (outing == saved) return@withLock
                val id = outingRepository.save(outing)
                sources.update { it.copy(saved = outing.copy(id = id)) }
                if (saved == null) state.place?.let { placeRepository.markUsed(it.id) }
            }
        }
    }

    /** An outing ended or deleted elsewhere (notification, home screen) leaves the plan on screen, no longer kept. */
    private suspend fun forgetIfRemoved(outings: List<PlannedOuting>) {
        val saved = sources.value.saved ?: return
        if (outings.any { it.id == saved.id }) return
        // A list read before the last write may lack the outing: it is gone only if the database says so.
        if (outingRepository.get(saved.id) == null && sources.value.saved?.id == saved.id) {
            planned = false
            sources.update { it.copy(saved = null) }
        }
    }

    /**
     * Times that change without the user (a route found, new settings): a planned outing follows them.
     * Not the times computed while the drive is still being read (a reopened plan): they would replace
     * the kept ones. Each change goes through [persist], which compares with what was last written under
     * its lock: compared here, a write under way would hide that the drive came back to the kept times.
     */
    private suspend fun followComputedTimes() {
        uiState.filter { it.isPlanReady }.map { it.toPlannedOuting()?.times() }.distinctUntilChanged().collect { times ->
            if (times != null && planned) persist()
        }
    }

    private fun PlannedOuting.times() =
        listOf(start, expectedBack, latestBack, alertAt, departure, groupSize, choices?.nextCanyons?.map { it.from })

    private fun updateGearList(change: (GearListSettings) -> GearListSettings) {
        val updated = change(sources.value.gearList)
        sources.update { it.copy(gearList = updated) }
        viewModelScope.launch { outingPreferencesRepository.setGearList(updated) }
    }

    /** A change of the user, kept at once once the outing is planned. */
    private fun updateChoices(change: (OutingChoices) -> OutingChoices) {
        val before = choices.value ?: return
        choices.update { current -> current?.let(change) }
        if (choices.value != before) persist()
    }

    private suspend fun initChoices() {
        val settings = outingPreferencesRepository.observeSettings().first()
        val places = placeRepository.observeAll().first()
        val stays = stayRepository.observeAll().first()
        val outings = outingRepository.observeAll().first()
        // The canyon first: its time zone gives "today" and the default start.
        sources.first { !it.isLoading }
        val today = LocalDate.now(localClock())
        val shared = sharedPayload?.let(ShareCodec::unpack)?.takeIf { it.canyonId == canyonId }
        // A day gone by is planned again on a day ahead, like a route.
        val sharedDay = shared?.date?.takeIf { !it.isBefore(today) }
        val existing = when {
            requestedOutingId > 0 -> outings.firstOrNull { it.id == requestedOutingId } ?: outingRepository.get(requestedOutingId)

            shared != null -> outings.firstOrNull { sharedCode != null && it.choices?.link?.code == sharedCode }
                ?: sharedDay?.let { day -> outings.firstOrNull { it.canyonId == canyonId && it.choices?.date == day } }

            requestedDate == null -> outings.firstOrNull { it.canyonId == canyonId }

            else -> outings.firstOrNull { it.canyonId == canyonId && it.choices?.date == requestedDate }
        }
        if (shared != null && existing == null) {
            startFromLink(shared, sharedDay, settings, places, stays, outings)
            return
        }
        // The same outing already on this phone: what the link holds now is offered, not imposed.
        val alreadyMatches = existing?.choices?.link?.let { it.code == sharedCode && it.version >= sharedVersion } == true
        if (shared != null && existing != null && sharedDay != null && !alreadyMatches) {
            sources.update { it.copy(linkUpdate = LinkUpdate(shared, sharedCode, sharedVersion)) }
        }
        sources.update { it.copy(saved = existing, savedResolved = true) }
        planned = existing != null
        val kept = existing?.let { it.choices ?: legacyChoices(it) }
        when {
            // Another canyon for the day of a stay: the day, the group and the rest stay; what was the
            // previous canyon's (the canyons after it, the steps lengthened, its shuttle) goes.
            existing != null && kept != null && existing.canyonId != canyonId -> {
                choices.value = kept.copy(nextCanyons = emptyList(), adjustments = emptyMap(), withShuttle = null)
                awaitPlan()
                persist()
            }

            kept != null -> choices.value = kept

            else -> {
                val initial = newChoices(settings, places, stays, outings)
                choices.value = initial
                if (initial.date.isAfter(today) || requestedStayId > 0) {
                    awaitPlan()
                    if (initial.date.isAfter(today)) startEarlierIfLate(initial)
                }
                // A day of a stay was given a canyon: it is planned, and the stay shows it at once.
                if (requestedStayId > 0) {
                    plan()
                    sources.update { it.copy(addedToStay = true) }
                }
            }
        }
    }

    /**
     * An outing from someone's link: on its day with their timing, planned at once when asked
     * ([sharedPlan]); a route (or a day gone by) on the day of a new outing, at the pace of this phone.
     */
    private suspend fun startFromLink(
        shared: SharedOuting,
        day: LocalDate?,
        settings: OutingSettings,
        places: List<Place>,
        stays: List<Stay>,
        outings: List<PlannedOuting>,
    ) {
        // Not on this phone yet: nothing saved to wait for.
        sources.update { it.copy(savedResolved = true) }
        if (day != null) {
            val placeId = shared.place?.takeIf { shared.meetAtPlace }?.let { importPlace(it) }
            val link = sharedCode?.let { OutingLink(it, sharedVersion, isOwn = false) }
            choices.value = shared.toChoices(day, placeId, link)
            if (sharedPlan) {
                awaitPlan()
                plan()
                sources.update { it.copy(addedFromLink = true) }
            }
        } else {
            val initial = newChoices(settings, places, stays, outings)
            choices.value = shared.copy(timing = null, meetAtPlace = false, place = null)
                .toChoices(initial.date, null, null)
                .copy(anchorTime = initial.anchorTime)
                .withPlace(initial.placeId)
        }
    }

    /** The place a link names: one of this phone's places within [SAME_PLACE_KM], else a new one. */
    private suspend fun importPlace(place: SharedPlace): Long {
        val known = placeRepository.observeAll().first()
            .filter { haversineKm(it.latitude, it.longitude, place.latitude, place.longitude) <= SAME_PLACE_KM }
            .minByOrNull { haversineKm(it.latitude, it.longitude, place.latitude, place.longitude) }
        return known?.id ?: placeRepository.save(Place(name = place.name, latitude = place.latitude, longitude = place.longitude))
    }

    /** An outing added from someone's link: its link is read again (nothing offline), and a newer version offered. */
    private suspend fun checkLinkUpdate() {
        uiState.first { !it.isLoading }
        val link = sources.value.saved?.choices?.link?.takeIf { !it.isOwn && it.code.isNotEmpty() } ?: return
        val received = shareRepository.fetch(link.code).getOrNull() ?: return
        val outing = (received.content as? SharedContent.Outing)?.outing ?: return
        if (received.version > link.version && outing.canyonId == canyonId) {
            sources.update { it.copy(linkUpdate = LinkUpdate(outing, received.code, received.version)) }
        }
    }

    /**
     * A day ahead starts at nine by default; when the group would then be back after the sunset, it
     * starts at the latest time that keeps it in daylight, not before [EARLIEST_DEFAULT_START]. A
     * time the user already changed stays.
     */
    private fun startEarlierIfLate(initial: OutingChoices) {
        val latest = (uiState.value.daylight as? DaylightCheck.Late)?.latestAnchor ?: return
        val earlier = latest.withMinute(latest.minute - latest.minute % QUARTER_MINUTES).withSecond(0).withNano(0)
        if (earlier >= initial.anchorTime || earlier < EARLIEST_DEFAULT_START) return
        choices.update { if (it == initial) it.copy(anchorTime = earlier) else it }
    }

    /** Until the times can be computed. */
    private suspend fun awaitPlan() {
        uiState.first { it.isPlanReady }
    }

    /**
     * A new outing: today or tomorrow, from the place of the day. During a stay the group is the one
     * of its outing nearest in days, the same people most of the time; else the one of the settings.
     */
    private fun newChoices(settings: OutingSettings, places: List<Place>, stays: List<Stay>, outings: List<PlannedOuting>): OutingChoices {
        val now = LocalDateTime.now(localClock())
        val default = defaultChoices(now)
        val date = requestedDate ?: default.date
        val time = if (date == default.date) default.anchorTime else LocalTime.of(DEFAULT_HOUR, 0)
        val stay = stays.firstOrNull { it.id == requestedStayId }
        val place = places.firstOrNull { it.id == (stay?.placeId ?: requestedPlaceId) } ?: places.defaultFor(date, stays)
        val group = (stay ?: stays.firstOrNull { it.covers(date) && it.placeId == place?.id })
            ?.let { ofDay -> outings.filter(ofDay::includes).minByOrNull { abs(it.dayIn(zoneOf()).toEpochDay() - date.toEpochDay()) } }
            ?.choices
        return OutingChoices(
            date = date,
            anchorTime = time,
            groupSize = group?.groupSize ?: settings.defaultGroupSize,
            groupLevel = group?.groupLevel ?: settings.defaultGroupLevel,
            meetAtPlace = group?.meetAtPlace ?: false,
        ).withPlace(place?.id)
    }

    /** An outing saved before choices were kept: its day and walk start. */
    private fun legacyChoices(outing: PlannedOuting): OutingChoices {
        val start = outing.start.atZone(zoneOf()).toLocalDateTime()
        return OutingChoices(date = start.toLocalDate(), anchorTime = start.toLocalTime(), groupSize = outing.groupSize ?: 4)
    }

    /** Follows the drive of the place and parking on screen: estimate first, then the route. */
    private suspend fun followDrive() {
        // The place counts by its position: marking it used must not ask the route again.
        combine(
            uiState.map { state ->
                state.place?.copy(lastUsedAt = 0) to state.meetingParking
            }.distinctUntilChanged(),
            driveRefresh,
        ) { key, _ ->
            key
        }
            .collectLatest { (place, destination) ->
                if (place == null || destination == null) return@collectLatest
                getDriveTimeUseCase(place, canyonId, destination).collect { time ->
                    sources.update { it.copy(drive = DriveState(place.id, destination, time)) }
                }
            }
    }

    private fun load() {
        viewModelScope.launch {
            val detail = getCanyonPreviewUseCase(canyonId).getOrNull()
            sources.update { it.copy(canyon = detail, zone = detail?.timeZone(), isLoading = false) }
            detail ?: return@launch
            val online = connectivityObserver.isCurrentlyOnline()
            val weather = if (online) {
                getCanyonWeatherUseCase(detail).getOrNull() ?: getCanyonWeatherUseCase.cached(canyonId)
            } else {
                getCanyonWeatherUseCase.cached(canyonId)
            }
            sources.update { it.copy(weather = weather, predictions = getCanyonDebitPredictionsUseCase.cached(canyonId)) }
            // The estimate saved shows at once; online, it is computed again with the day's weather and reports.
            if (online) {
                getCanyonDebitPredictionsUseCase(detail).onSuccess { predictions -> sources.update { it.copy(predictions = predictions) } }
            }
        }
    }

    /** The sheets of the canyons added after the first one, and what the topos say of going on from each canyon, each read once. */
    private suspend fun loadNextCanyons() {
        choices.map { it?.nextCanyons.orEmpty().map(NextCanyon::canyonId) }.distinctUntilChanged().collect { ids ->
            ids.filterNot { it in sources.value.nextDetails }.forEach { id ->
                val detail = getCanyonPreviewUseCase(id).getOrNull()
                sources.update { it.copy(nextDetails = it.nextDetails + (id to detail)) }
            }
            (listOf(canyonId) + ids).filterNot { it in sources.value.chains }.forEach { id ->
                val chains = canyonRepository.getChainsFrom(id)
                sources.update { it.copy(chains = it.chains + (id to chains)) }
            }
        }
    }

    private fun buildState(choices: OutingChoices?, sources: Sources): OutingPlanUiState {
        val zone = zoneOf(sources)
        val today = LocalDate.now(clock.withZone(zone))
        val current = choices ?: defaultChoices(LocalDateTime.now(clock.withZone(zone)))
        // Added from someone's link: their timing, so that everyone has the same times.
        val settings = current.timing?.settings ?: sources.settings
        val personalPace = if (current.timing != null) current.timing?.personalPace else sources.personalPace
        val pace = OutingPace.of(settings, current.groupSize, current.groupLevel, personalPace)
        val detail = sources.canyon
        val canyon = detail?.canyon
        val approach = CanyonDuration.parse(canyon?.tempsApproche)
        val descent = CanyonDuration.parse(canyon?.tempsDescente)
        val back = CanyonDuration.parse(canyon?.tempsRetour)
        val nextCanyons = nextCanyonStates(detail, current.nextCanyons, sources.nextDetails, sources.chains)
        val nextLoaded = current.nextCanyons.all { it.canyonId in sources.nextDetails }
        val lastDetail = nextCanyons.lastOrNull()?.detail ?: detail
        // The shuttle of the day joins the end of the last canyon to the start of the first one.
        val shuttles = (listOf(canyon) + nextCanyons.map { it.detail?.canyon }).mapNotNull { Shuttle.parse(it?.navette) }
        val sheetShuttle = shuttles.takeIf { it.isNotEmpty() }?.let { Shuttle(it.sumOf(Shuttle::distanceKm)) }
        val withShuttle = sheetShuttle != null && current.withShuttle != false
        val place = sources.places.firstOrNull { it.id == current.placeId }
        val meetingParking = if (withShuttle) {
            lastDetail?.geoPoints?.firstOrNull { it.type == GeoPointType.PARKING_AVAL } ?: detail?.meetingParking(true)
        } else {
            detail?.meetingParking(false)
        }
        val drive = sources.drive?.takeIf { it.placeId == place?.id && it.destination == meetingParking }?.time
        val schedule = detail?.takeIf { nextLoaded }?.let {
            OutingSchedule.compute(
                OutingScheduleInput(
                    date = current.date,
                    anchor = current.anchor,
                    anchorTime = current.anchorTime,
                    driveMinutes = drive?.minutes,
                    shuttle = sheetShuttle?.takeIf { withShuttle },
                    approach = approach,
                    descent = descent,
                    back = back,
                    pace = pace,
                    settings = settings,
                    adjustments = current.adjustments,
                    nextCanyons = nextCanyons.map { next ->
                        val sheet = next.detail?.canyon
                        NextCanyonInput(
                            link = next.canyon.link,
                            approach = CanyonDuration.parse(sheet?.tempsApproche),
                            descent = CanyonDuration.parse(sheet?.tempsDescente),
                            back = CanyonDuration.parse(sheet?.tempsRetour),
                            driveMinutes = next.drive?.minutes,
                            betweenMinutes = next.chain?.minutesFor(next.canyon.link),
                            adjustments = next.canyon.adjustments,
                        )
                    },
                ),
            )
        }
        // An older forecast no longer tells the day: none rather than a stale storm or sun.
        val dayWeather = sources.weather?.takeIf { it.isFresh(clock.instant()) }?.dayOf(current.date)
        val sunset = dayWeather?.sunset ?: detail?.let { computedSunset(it, current.date, zone) }
        val expectedBack = schedule?.let { it.backAtCar?.estimate ?: it.walkStart.plus(UNKNOWN_DURATION_ASSUMPTION) }
        val latestBack = schedule?.let { it.backAtCar?.latest ?: it.walkStart.plus(UNKNOWN_DURATION_ASSUMPTION) }
        val alertAt = latestBack?.plusHours(current.alertMarginHours.toLong())?.plusMinutes(current.alertDelayMinutes.toLong())
        val saved = sources.saved
        val informedAlertAt = saved?.informedAlertAt
        return OutingPlanUiState(
            canyon = detail,
            isLoading = sources.isLoading || choices == null || !sources.savedResolved,
            choices = current,
            today = today,
            zone = zone,
            season =
                CanyonSeasonality.best(sources.precomputedSeasonality, sources.reports)?.seasonCheck(current.date) ?: SeasonCheck.Unknown,
            settings = settings,
            pace = pace,
            personalPace = sources.personalPace,
            places = sources.places,
            place = place,
            drive = drive,
            sheetShuttle = sheetShuttle,
            withShuttle = withShuttle,
            meetingParking = meetingParking,
            approach = approach,
            descent = descent,
            back = back,
            schedule = schedule,
            sunset = sunset,
            daylight = schedule?.let { DaylightCheck.of(it, sunset) } ?: DaylightCheck.Unknown,
            dayWeather = dayWeather,
            estimate = sources.predictions?.predictions?.firstOrNull { it.date == current.date },
            lastReport = sources.lastReport,
            emergencyNumbers = canyon?.pays?.let(EmergencyNumbers::forCountries) ?: listOf(EmergencyNumbers.EUROPEAN),
            downstreamParking = lastDetail?.geoPoints?.firstOrNull { it.type == GeoPointType.PARKING_AVAL },
            upstreamParking = detail?.geoPoints?.firstOrNull { it.type == GeoPointType.PARKING_AMONT },
            savedOuting = saved,
            stage = when {
                saved == null -> OutingStage.NEW
                sources.underwayId == saved.id -> OutingStage.UNDERWAY
                else -> OutingStage.PLANNED
            },
            expectedBack = expectedBack,
            latestBack = latestBack,
            alertAt = alertAt,
            memo = sources.memo,
            gearList = sources.gearList,
            gear = gearChecklist(
                sources.gearList,
                GearContext(
                    ropeLengthMeters = (
                        listOf(canyon?.cordeMin) + nextCanyons.map {
                            it.detail?.canyon?.cordeMin
                        }
                        ).filterNotNull().maxOrNull(),
                    shuttleKm = sheetShuttle?.takeIf { withShuttle }?.distanceKm?.roundToInt(),
                    longestOnFootMinutes = schedule?.longestOnFoot?.toMinutes(),
                ),
            ),
            messageSections = sources.messageSections,
            alertChangedSinceInformed = informedAlertAt != null && alertAt != null && informedAlertAt != alertAt.toInstant(zone),
            addedToStay = sources.addedToStay,
            nextCanyons = nextCanyons,
            deleted = sources.deleted,
            preparingLink = sources.preparingLink,
            preparedLink = sources.preparedLink,
            linkUpdate = sources.linkUpdate,
            addedFromLink = sources.addedFromLink,
        ).let { state ->
            val published = current.link?.takeIf { it.isOwn }?.publishedFingerprint
            if (published == null ||
                !state.isPlanReady
            ) {
                state
            } else {
                state.copy(ownLinkOutdated = state.toSharedOuting()?.fingerprint() != published)
            }
        }
    }

    /** The canyons after the first one, with the drive from the end of the one before when they are reached by car. */
    private fun nextCanyonStates(
        first: CanyonDetail?,
        next: List<NextCanyon>,
        details: Map<Int, CanyonDetail?>,
        chains: Map<Int, List<CanyonChain>>,
    ): List<NextCanyonState> {
        var previous = first
        var previousId = canyonId
        return next.map { canyon ->
            val detail = details[canyon.canyonId]
            val from = previous?.let {
                it.geoPoints.firstOrNull { point -> point.type == GeoPointType.PARKING_AVAL }
                    ?: it.meetingParking(false)
            }
            val to = detail?.meetingParking(false)
            val drive = if (from != null &&
                to != null
            ) {
                DriveTime.estimate(from.latitude, from.longitude, to.latitude, to.longitude)
            } else {
                null
            }
            val chain = chains[previousId]?.firstOrNull { it.toCanyonId == canyon.canyonId }
            previous = detail
            previousId = canyon.canyonId
            NextCanyonState(canyon, detail, drive, chain)
        }
    }

    private fun OutingPlanUiState.toPlannedOuting(): PlannedOuting? {
        val canyon = canyon?.canyon ?: return null
        val schedule = schedule ?: return null
        return PlannedOuting(
            canyonId = canyon.id,
            canyonName = canyon.nom,
            start = schedule.walkStart.toInstant(zone),
            expectedBack = expectedBack?.toInstant(zone) ?: return null,
            alertAt = alertAt?.toInstant(zone) ?: return null,
            latestBack = latestBack?.toInstant(zone) ?: return null,
            departure = schedule.leavePlace?.toInstant(zone),
            groupSize = choices.groupSize,
            choices = choices.copy(
                nextCanyons = choices.nextCanyons.mapIndexed { index, next ->
                    val previousEnd = if (index == 0) schedule.descentEnd else schedule.nextCanyons.getOrNull(index - 1)?.descentEnd
                    next.copy(from = previousEnd?.estimate?.toInstant(zone))
                },
            ),
        )
    }

    /** Offline sunset at the start of the canyon (parking, else entry, else any point). */
    private fun computedSunset(detail: CanyonDetail, date: LocalDate, zone: ZoneId): LocalTime? {
        val point = detail.geoPoints.firstOrNull { it.type == GeoPointType.PARKING_AMONT }
            ?: detail.geoPoints.firstOrNull { it.type == GeoPointType.ENTREE }
            ?: detail.geoPoints.firstOrNull()
            ?: return null
        return SunCalculator.sunTimes(date, point.latitude, point.longitude, zone).sunset
    }

    private fun LocalDateTime.toInstant(zone: ZoneId): Instant = atZone(zone).toInstant()

    /**
     * The canyon's time zone, from its country and position; else the one of its forecast; else,
     * before the canyon is read, the phone's.
     */
    private fun zoneOf(sources: Sources = this.sources.value): ZoneId = sources.zone
        ?: sources.weather?.timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: clock.zone

    /** The clock in the canyon's hours: "today" and "now" of the plan. */
    private fun localClock(): Clock = clock.withZone(zoneOf())

    private data class Sources(
        val canyon: CanyonDetail? = null,
        /** The time zone of [canyon], found offline. */
        val zone: ZoneId? = null,
        val isLoading: Boolean = true,
        val weather: CanyonWeather? = null,
        val predictions: CanyonDebitPredictions? = null,
        val lastReport: Debit? = null,
        /** The flow reports of the canyon kept on the phone. */
        val reports: List<Debit> = emptyList(),
        /** The months of the canyon computed in advance (the app's file). */
        val precomputedSeasonality: CanyonSeasonality? = null,
        val outings: List<PlannedOuting> = emptyList(),
        /** The outing as this screen last kept it: the base of the next write, whatever the database read says. */
        val saved: PlannedOuting? = null,
        /**
         * [saved] read once at the opening. Until then the plan is loading: the choices and the sources are
         * two flows, so the choices of a planned outing can arrive before it, and the plan would look new.
         */
        val savedResolved: Boolean = false,
        val underwayId: Long? = null,
        val memo: String? = null,
        val settings: OutingSettings = OutingSettings.DEFAULT,
        val personalPace: PersonalPace? = null,
        val places: List<Place> = emptyList(),
        val stays: List<Stay> = emptyList(),
        val drive: DriveState? = null,
        /** The sheets of the canyons after the first one, by id; null when one could not be read. */
        val nextDetails: Map<Int, CanyonDetail?> = emptyMap(),
        /** What the topos say of going on from each canyon of the outing, by the canyon it starts from. */
        val chains: Map<Int, List<CanyonChain>> = emptyMap(),
        val gearList: GearListSettings = GearListSettings(),
        val messageSections: Map<MessageAudience, Set<MessageSection>> = MessageAudience.entries.associateWith { it.defaultSections },
        val addedToStay: Boolean = false,
        val deleted: Boolean = false,
        val preparingLink: LinkUse? = null,
        val preparedLink: PreparedLink? = null,
        val linkUpdate: LinkUpdate? = null,
        val addedFromLink: Boolean = false,
    )

    companion object {
        /** When the sheet does not give every duration, the relative is told a full day. */
        val UNKNOWN_DURATION_ASSUMPTION: Duration = Duration.ofHours(8)

        const val MAX_NOTE_LENGTH = 500

        /** A place of a link this close to one of the phone's places is that place. */
        private const val SAME_PLACE_KM = 0.15

        private const val NEARBY_KM = 30.0
        private const val MAX_CANDIDATES = 20
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Today at the next quarter hour in the morning, else tomorrow at nine. */
        internal fun defaultChoices(now: LocalDateTime): OutingChoices = if (now.hour < LATEST_SAME_DAY_START_HOUR) {
            val minutes = now.minute
            val next = now.withSecond(0).withNano(0).plusMinutes(((15 - minutes % 15) % 15).toLong())
            OutingChoices(date = next.toLocalDate(), anchorTime = next.toLocalTime())
        } else {
            OutingChoices(date = now.toLocalDate().plusDays(1), anchorTime = LocalTime.of(DEFAULT_HOUR, 0))
        }

        private const val LATEST_SAME_DAY_START_HOUR = 13
        private const val DEFAULT_HOUR = 9
        private const val QUARTER_MINUTES = 15

        /** A default start is not earlier: the group could not leave sooner. */
        private val EARLIEST_DEFAULT_START: LocalTime = LocalTime.of(6, 0)
    }
}

/** The canyon's time zone, offline, from its country and the position of its parking or first point. */
internal fun CanyonDetail.timeZone(): ZoneId? {
    val point = geoPoints.firstOrNull { it.type == GeoPointType.PARKING_AMONT } ?: geoPoints.firstOrNull()
    return CanyonTimeZone.of(canyon.pays, point?.latitude, point?.longitude)
}

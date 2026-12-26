package fr.descentecanyon.app.ui.outing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.error.suspendRunCatching
import fr.descentecanyon.app.domain.model.AppLinks
import fr.descentecanyon.app.domain.model.CanyonLink
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.GearGroup
import fr.descentecanyon.app.domain.model.GearItem
import fr.descentecanyon.app.domain.model.GearKey
import fr.descentecanyon.app.domain.model.GearListSettings
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.domain.model.MessageSection
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingLink
import fr.descentecanyon.app.domain.model.OutingPhase
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.ShareCodec
import fr.descentecanyon.app.domain.model.SharedContent
import fr.descentecanyon.app.domain.model.SharedOuting
import fr.descentecanyon.app.domain.model.SharedPlace
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.agenda
import fr.descentecanyon.app.domain.model.meetingParking
import fr.descentecanyon.app.domain.model.timeZone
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
import fr.descentecanyon.app.domain.repository.VigilanceRepository
import fr.descentecanyon.app.domain.usecase.EndOutingUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonDebitPredictionsUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonPreviewUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonWeatherUseCase
import fr.descentecanyon.app.domain.usecase.GetDriveTimeUseCase
import fr.descentecanyon.app.domain.usecase.GetPersonalPaceUseCase
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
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
    private val vigilanceRepository: VigilanceRepository,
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
    private val sources = MutableStateFlow(OutingSources())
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
                    val ids = listOf(canyonId) + choices.value?.nextCanyons.orEmpty().map { it.canyonId }
                    CanyonPickerState(query, canyonCandidates(catalog, query, ids, chains), isLoading = false)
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
        viewModelScope.launch { loadNextEstimates() }
        viewModelScope.launch { followVigilance() }
        viewModelScope.launch { followComputedTimes() }
        viewModelScope.launch { checkLinkUpdate() }
    }

    /** Leaving now, already at the parking or about to: today, the time set now; the place follows the day. */
    fun departNow() {
        val now = LocalDateTime.now(localClock()).truncatedTo(ChronoUnit.MINUTES)
        updateChoices { choices -> choices.onDay(now.toLocalDate()).copy(anchorTime = now.toLocalTime()) }
    }

    /** The starting place follows the day while it is the default one: the campsite on the days of a stay, home after. */
    fun selectDate(date: LocalDate) = updateChoices { it.onDay(date) }

    private fun OutingChoices.onDay(date: LocalDate): OutingChoices = onDate(date, sources.value.places, sources.value.stays)

    /** The time set is leaving the place when there is one, else arriving at the parking (an outing of 2.7 may differ). */
    fun selectAnchorTime(time: LocalTime) = updateChoices { it.copy(anchorTime = time).withPlace(it.placeId) }

    /** Null: no starting place, the time set is the arrival at the parking. */
    fun selectPlace(placeId: Long?) = updateChoices { it.withPlace(placeId) }

    fun selectGroupSize(size: Int) = updateChoices { it.copy(groupSize = size.coerceIn(OutingSettings.GROUP_SIZE_RANGE)) }

    fun selectGroupLevel(level: GroupLevel) = updateChoices { it.copy(groupLevel = level) }

    fun selectShuttle(withShuttle: Boolean) = updateChoices { it.copy(withShuttle = withShuttle) }

    fun selectAlertMargin(hours: Int) = updateChoices { it.copy(alertMarginHours = hours) }

    /** Lengthens or shortens a step of the [canyon]-th canyon (0: the first) for this outing; 0 minutes brings back the computed time. */
    fun adjustPhase(canyon: Int, phase: OutingPhase, minutes: Int) = updateChoices { it.withAdjustment(canyon, phase, minutes) }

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
        updateChoices { it.withCanyonAdded(canyonId, candidate) }
    }

    /** [index] counts the canyons after the first one. */
    fun removeCanyon(index: Int) = updateChoices { it.withoutNextCanyon(index) }

    fun selectLink(index: Int, link: CanyonLink) = updateChoices { choices -> choices.withNextCanyon(index) { it.copy(link = link) } }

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
                val stayId = stayIdFor(saved, requestedStayId, current.stays, state.choices.date)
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
        uiState.filter { it.isPlanReady }.map { it.toPlannedOuting()?.followedTimes() }.distinctUntilChanged().collect { times ->
            if (times != null && planned) persist()
        }
    }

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
        val sharedDay = dayStillAhead(shared?.date, today)
        val existing = when {
            requestedOutingId > 0 -> outings.firstOrNull { it.id == requestedOutingId } ?: outingRepository.get(requestedOutingId)
            shared != null -> outings.outingOfLink(canyonId, sharedCode, sharedDay)
            else -> outings.outingOfCanyon(canyonId, requestedDate)
        }
        if (shared != null && existing == null) {
            startFromLink(shared, sharedDay, settings, places, stays, outings)
            return
        }
        // The same outing already on this phone: what the link holds now is offered, not imposed.
        if (shared != null && existing != null && sharedDay != null && !existing.holdsLinkVersion(sharedCode, sharedVersion)) {
            sources.update { it.copy(linkUpdate = LinkUpdate(shared, sharedCode, sharedVersion)) }
        }
        sources.update { it.copy(saved = existing, savedResolved = true) }
        planned = existing != null
        val kept = existing?.let { it.choices ?: legacyChoices(it, zoneOf()) }
        when {
            // Another canyon for the day of a stay.
            existing != null && kept != null && existing.canyonId != canyonId -> {
                choices.value = kept.forAnotherCanyon()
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
            choices.value = shared.asRouteChoices(initial)
        }
    }

    /** The place a link names: one of this phone's places close to it ([samePlaceAs]), else a new one. */
    private suspend fun importPlace(place: SharedPlace): Long {
        val known = placeRepository.observeAll().first().samePlaceAs(place)
        return known?.id ?: placeRepository.save(Place(name = place.name, latitude = place.latitude, longitude = place.longitude))
    }

    /** An outing added from someone's link: its link is read again (nothing offline), and a newer version offered. */
    private suspend fun checkLinkUpdate() {
        uiState.first { !it.isLoading }
        val link = sources.value.saved?.followedLink() ?: return
        val received = shareRepository.fetch(link.code).getOrNull() ?: return
        val outing = received.newerOutingThan(link, canyonId) ?: return
        sources.update { it.copy(linkUpdate = LinkUpdate(outing, received.code, received.version)) }
    }

    /** A day ahead that would end at night starts earlier ([earlierStart]); a time the user already changed stays. */
    private fun startEarlierIfLate(initial: OutingChoices) {
        val latest = (uiState.value.daylight as? DaylightCheck.Late)?.latestAnchor ?: return
        val earlier = earlierStart(latest, initial.anchorTime) ?: return
        choices.update { if (it == initial) it.copy(anchorTime = earlier) else it }
    }

    /** Until the times can be computed. */
    private suspend fun awaitPlan() {
        uiState.first { it.isPlanReady }
    }

    private fun newChoices(settings: OutingSettings, places: List<Place>, stays: List<Stay>, outings: List<PlannedOuting>): OutingChoices =
        newOutingChoices(
            now = LocalDateTime.now(localClock()),
            requestedDate = requestedDate,
            requestedPlaceId = requestedPlaceId,
            requestedStayId = requestedStayId,
            settings = settings,
            places = places,
            stays = stays,
            outings = outings,
            zone = zoneOf(),
        )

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
            val online = connectivityObserver.isCurrentlyOnline()
            // What the phone kept shows at once, with its date: at the canyon the network may take long to fail.
            val keptWeather = detail?.let { getCanyonWeatherUseCase.cached(canyonId) }
            val keptPredictions = detail?.let { getCanyonDebitPredictionsUseCase.cached(canyonId) }
            sources.update {
                it.copy(
                    canyon = detail,
                    zone = detail?.timeZone(),
                    weather = keptWeather,
                    predictions = keptPredictions,
                    isWeatherLoading = detail != null && online,
                    isLoading = false,
                )
            }
            detail ?: return@launch
            if (online) {
                val weather = getCanyonWeatherUseCase(detail).getOrNull()
                sources.update { it.copy(weather = weather ?: it.weather, isWeatherLoading = false) }
                getCanyonDebitPredictionsUseCase(detail).onSuccess { predictions -> sources.update { it.copy(predictions = predictions) } }
            }
        }
    }

    /** The flows of the day for the canyons added after the first one: the day is judged on each of them. */
    private suspend fun loadNextEstimates() {
        choices.map {
            it?.nextCanyons.orEmpty().map(NextCanyon::canyonId) to it?.date
        }.distinctUntilChanged().collectLatest { (ids, date) ->
            if (ids.isEmpty() || date == null) return@collectLatest
            getCanyonDebitPredictionsUseCase.ofDay(ids, date).collect { estimates -> sources.update { it.copy(nextEstimates = estimates) } }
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

    /** The vigilance over the catchments of every canyon of the outing: the one kept at once, then a newer one. */
    private suspend fun followVigilance() {
        if (connectivityObserver.isCurrentlyOnline()) {
            viewModelScope.launch { vigilanceRepository.refreshIfOlderThan(VIGILANCE_CHECK_AFTER) }
        }
        choices.map { listOf(canyonId) + it?.nextCanyons.orEmpty().map(NextCanyon::canyonId) }
            .distinctUntilChanged()
            .flatMapLatest(vigilanceRepository::observe)
            .collect { vigilance -> sources.update { it.copy(vigilance = vigilance) } }
    }

    /** The clock in the canyon's hours: "today" and "now" of the plan. */
    private fun localClock(): Clock = clock.withZone(zoneOf())

    private fun zoneOf(): ZoneId = sources.value.zoneIn(clock)

    private fun buildState(choices: OutingChoices?, sources: OutingSources): OutingPlanUiState =
        buildOutingState(canyonId, choices, sources, clock)

    companion object {
        const val MAX_NOTE_LENGTH = 500

        private const val STOP_TIMEOUT_MS = 5_000L
        private val VIGILANCE_CHECK_AFTER: Duration = Duration.ofMinutes(10)
    }
}

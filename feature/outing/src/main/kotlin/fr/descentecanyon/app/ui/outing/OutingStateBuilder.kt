package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.CanyonChain
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonDuration
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.EmergencyNumbers
import fr.descentecanyon.app.domain.model.GearContext
import fr.descentecanyon.app.domain.model.GearListSettings
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.domain.model.MessageSection
import fr.descentecanyon.app.domain.model.NextCanyonInput
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingPace
import fr.descentecanyon.app.domain.model.OutingSchedule
import fr.descentecanyon.app.domain.model.OutingScheduleInput
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.PersonalPace
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.gearChecklist
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** Everything read for the plan; with the choices of the user, it gives the screen state ([buildOutingState]). */
internal data class OutingSources(
    val canyon: CanyonDetail? = null,
    /** The time zone of [canyon], found offline. */
    val zone: ZoneId? = null,
    val isLoading: Boolean = true,
    val weather: CanyonWeather? = null,
    val isWeatherLoading: Boolean = false,
    val predictions: CanyonDebitPredictions? = null,
    /** Of every canyon of the outing. */
    val vigilance: CanyonVigilance? = null,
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
    /** The flows estimated for the canyons after the first one, on the day of the outing, by id. */
    val nextEstimates: Map<Int, DailyDebitPrediction> = emptyMap(),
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

/**
 * The canyon's time zone, from its country and position; else the one of its forecast; else,
 * before the canyon is read, the phone's.
 */
internal fun OutingSources.zoneIn(clock: Clock): ZoneId = zone
    ?: weather?.timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    ?: clock.zone

/** The screen state of the plan of the canyon [canyonId]; [choices] null until the first ones are set. */
internal fun buildOutingState(canyonId: Int, choices: OutingChoices?, sources: OutingSources, clock: Clock): OutingPlanUiState {
    val zone = sources.zoneIn(clock)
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
    val nextCanyons = nextCanyonStates(detail, canyonId, current.nextCanyons, sources.nextDetails, sources.chains).map { next ->
        // Nor for a forbidden canyon, like the first one.
        next.copy(
            estimate = sources.nextEstimates[next.canyon.canyonId]
                ?.takeIf { it.date == current.date && next.detail?.canyon?.isForbidden != true },
        )
    }
    val nextLoaded = current.nextCanyons.all { it.canyonId in sources.nextDetails }
    val lastDetail = nextCanyons.lastOrNull()?.detail ?: detail
    val sheetShuttle = dayShuttle(listOf(canyon) + nextCanyons.map { it.detail?.canyon })
    val withShuttle = sheetShuttle != null && current.withShuttle != false
    val place = sources.places.firstOrNull { it.id == current.placeId }
    val meetingParking = outingMeetingParking(detail, lastDetail, withShuttle)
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
    val expectedBack = schedule?.expectedBackAtCar()
    val latestBack = schedule?.latestBackAtCar()
    val alertAt = latestBack?.let { alertTime(it, current.alertMarginHours, current.alertDelayMinutes) }
    val saved = sources.saved
    return OutingPlanUiState(
        canyon = detail,
        isWeatherLoading = sources.isWeatherLoading,
        isLoading = sources.isLoading || choices == null || !sources.savedResolved,
        choices = current,
        today = today,
        zone = zone,
        season = CanyonSeasonality.best(sources.precomputedSeasonality, sources.reports)?.seasonCheck(current.date) ?: SeasonCheck.Unknown,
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
        forecastAt = sources.weather?.fetchedAt?.takeIf { dayWeather != null },
        // None for a forbidden canyon, on the plan nor in the message shared.
        estimate = sources.predictions?.predictions?.takeUnless { canyon?.isForbidden == true }?.firstOrNull { it.date == current.date },
        estimateAt = sources.predictions?.computedAt,
        vigilance = outingVigilance(sources.vigilance, current.date, schedule?.walkStart, latestBack, zone, clock.instant()),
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
                ropeLengthMeters = (listOf(canyon?.cordeMin) + nextCanyons.map { it.detail?.canyon?.cordeMin }).filterNotNull().maxOrNull(),
                shuttleKm = sheetShuttle?.takeIf { withShuttle }?.distanceKm?.roundToInt(),
                longestOnFootMinutes = schedule?.longestOnFoot?.toMinutes(),
            ),
        ),
        messageSections = sources.messageSections,
        alertChangedSinceInformed = alertChangedSince(saved?.informedAlertAt, alertAt, zone),
        addedToStay = sources.addedToStay,
        nextCanyons = nextCanyons,
        deleted = sources.deleted,
        preparingLink = sources.preparingLink,
        preparedLink = sources.preparedLink,
        linkUpdate = sources.linkUpdate,
        addedFromLink = sources.addedFromLink,
    ).let { state ->
        val published = current.link?.takeIf { it.isOwn }?.publishedFingerprint
        if (published == null || !state.isPlanReady) {
            state
        } else {
            state.copy(ownLinkOutdated = state.toSharedOuting()?.fingerprint() != published)
        }
    }
}

/**
 * What the [vigilance] says of the outing of [date], from [walkStart] to [latestBack] (the whole day when
 * its times are unknown). Null when over, and when no recent bulletin covers it.
 */
internal fun outingVigilance(
    vigilance: CanyonVigilance?,
    date: LocalDate,
    walkStart: LocalDateTime?,
    latestBack: LocalDateTime?,
    zone: ZoneId,
    now: Instant,
): OutingVigilance? {
    if (vigilance == null) return null
    val start = (walkStart ?: date.atStartOfDay()).atZone(zone).toInstant()
    val end = (latestBack ?: date.plusDays(1).atStartOfDay()).atZone(zone).toInstant()
    if (!end.isAfter(now)) return null
    val status = vigilance.statusDuring(maxOf(start, now), end, now) ?: return null
    return OutingVigilance(status, vigilance.departments.joinToString { it.name }, vigilance.bulletin.issuedAt, now)
}

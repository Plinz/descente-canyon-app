package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.CanyonChain
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonDuration
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DailyWeather
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.EmergencyNumber
import fr.descentecanyon.app.domain.model.EmergencyNumbers
import fr.descentecanyon.app.domain.model.GearItem
import fr.descentecanyon.app.domain.model.GearListSettings
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.domain.model.MessageSection
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingPace
import fr.descentecanyon.app.domain.model.OutingSchedule
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.PersonalPace
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.Shuttle
import fr.descentecanyon.app.domain.model.VigilanceStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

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
    /** The flow estimated for the day of the outing. */
    val estimate: DailyDebitPrediction? = null,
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

/** Where the group stands in its day: what the screen puts first, and what there is to decide. */
enum class OutingMoment {
    /** Before the day, or not planned yet: go or give up. */
    PREPARATION,

    /** At the car park, before the canyon: go or give up. */
    ARRIVAL,

    /** From the start of the descent: go on or get out. */
    DESCENT,
}

/** The moment of the outing at [now], in the canyon's hours. */
internal fun OutingPlanUiState.momentAt(now: LocalDateTime): OutingMoment {
    val schedule = schedule ?: return OutingMoment.PREPARATION
    // An outing planned for later, or over, is prepared; between the car park and the start on foot it is not under way yet.
    val onSite = savedOuting != null && !now.isBefore(schedule.arriveParking) &&
        (stage == OutingStage.UNDERWAY || now.isBefore(schedule.walkStart))
    return when {
        !onSite -> OutingMoment.PREPARATION
        now.isBefore(schedule.descentStart?.estimate ?: schedule.walkStart) -> OutingMoment.ARRIVAL
        else -> OutingMoment.DESCENT
    }
}

/** What the last bulletin, issued at [issuedAt], says of the hours of the outing. */
data class OutingVigilance(val status: VigilanceStatus, val departments: String, val issuedAt: Instant, val readAt: Instant)

data class OutingPlanUiState(
    val canyon: CanyonDetail? = null,
    val isLoading: Boolean = true,
    /** The forecast is being read: without one yet, nothing says there is none. */
    val isWeatherLoading: Boolean = false,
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
    /** When the forecast of [dayWeather] was downloaded. */
    val forecastAt: Instant? = null,
    val estimate: DailyDebitPrediction? = null,
    /** When [estimate] was computed. */
    val estimateAt: Instant? = null,
    /** Météo-France's vigilance during the outing; null when no recent bulletin covers it. */
    val vigilance: OutingVigilance? = null,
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

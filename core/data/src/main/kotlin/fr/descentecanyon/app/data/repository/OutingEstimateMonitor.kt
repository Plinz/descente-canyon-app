package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.data.local.user.dao.KeyValueDao
import fr.descentecanyon.app.data.local.user.entity.KeyValueEntity
import fr.descentecanyon.app.data.util.StoredJson
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonTimeZone
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.EdfPracticabilityCondition
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.VigilanceLevel
import fr.descentecanyon.app.domain.model.VigilanceStatus
import fr.descentecanyon.app.domain.model.VigilanceWarning
import fr.descentecanyon.app.domain.model.WeatherRisk
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.EdfPracticabilityRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.VigilanceRepository
import fr.descentecanyon.app.domain.repository.WeatherRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** The day of [outing] became a high-flow risk at [canyonName] (one of its canyons). */
data class OutingFlowAlert(
    val outing: PlannedOuting,
    val canyonId: Int,
    val canyonName: String,
    /** Days from today to the outing: 0, 1 or 2. */
    val horizonDays: Int,
    val prediction: DailyDebitPrediction,
)

/**
 * The reservoir above [canyonName] is in EDF's red zone (high risk of a spill within 4 hours) on the
 * day of [outing], before it starts.
 */
data class OutingDamAlert(
    val outing: PlannedOuting,
    val canyonId: Int,
    val canyonName: String,
    val reservoirName: String,
    val day: LocalDate,
)

/** A storm or heavy rain appeared in the forecast at [canyonName] for the day of [outing]. */
data class OutingWeatherAlert(
    val outing: PlannedOuting,
    val canyonId: Int,
    val canyonName: String,
    /** Days from today to the outing: 0, 1 or 2. */
    val horizonDays: Int,
    val risk: WeatherRisk,
)

/** Météo-France's vigilance is above green during [outing], on a department its canyons reach. */
data class OutingVigilanceAlert(
    val outing: PlannedOuting,
    /** The highest colour of the hours of the outing. */
    val warning: VigilanceWarning,
    val issuedAt: Instant,
    /** Days from today to the outing: 0 or 1. */
    val horizonDays: Int,
) {
    /** Yellow comes one summer day in four: said without a sound. */
    val isSilent: Boolean get() = warning.level == VigilanceLevel.YELLOW
}

/**
 * Keeps the flow estimates of the planned outings fresh, in the background: the evening before and
 * the morning of an outing, the server's file is read again and kept (the plan shows it offline, in
 * the mountains). When the day of an outing becomes a high-flow risk at one of its canyons, it is
 * told once; the risk falling back re-arms the alert. A forbidden canyon has no estimate, so no such
 * alert. On the day of an outing, the EDF status of the
 * canyons below a dam (Ma Rivière et moi) is read too: the red zone is told the same way. So are a
 * storm or heavy rain appearing in the forecast of the day of an outing. Météo-France's vigilance
 * during the hours of an outing is told once too, then again only if its colour gets worse.
 */
@Singleton
class OutingEstimateMonitor @Inject constructor(
    private val outingRepository: OutingRepository,
    private val canyonRepository: CanyonRepository,
    private val predictionRepository: DebitPredictionRepository,
    private val edfRepository: EdfPracticabilityRepository,
    private val weatherRepository: WeatherRepository,
    private val vigilanceRepository: VigilanceRepository,
    private val appServer: AppServerRepository,
    private val keyValueDao: KeyValueDao,
    private val connectivityObserver: ConnectivityObserver,
    private val clock: Clock,
) {

    /** True while an outing is planned and not started: its day will come within the days estimated. */
    fun isWatched(outings: List<PlannedOuting>): Boolean {
        val now = clock.instant()
        return outings.any { it.start.isAfter(now) }
    }

    /** Reads the estimates again (online) and returns the outings whose day just became a high-flow risk. */
    suspend fun refresh(): List<OutingFlowAlert> {
        if (!connectivityObserver.isCurrentlyOnline()) return emptyList()
        appServer.refreshIfOlderThan(ESTIMATES_MAX_AGE)
        return newAlerts(STATE_KEY, LAST_ALERTED_DAY) { (outing, detail, day, horizon) ->
            val prediction = if (detail.canyon.isForbidden) {
                null
            } else {
                predictionRepository.getCachedPredictions(
                    detail.canyon.id,
                )?.forDate(day)
            }
            when {
                prediction == null -> Check.Unknown
                prediction.level != PredictedDebitLevel.HIGH -> Check.Clear
                else -> Check.Risk(OutingFlowAlert(outing, detail.canyon.id, detail.canyon.nom, horizon, prediction))
            }
        }
    }

    /** [alert] was shown: it is not repeated while the risk stays. */
    suspend fun markAlerted(alert: OutingFlowAlert) = markAlerted(STATE_KEY, alert.outing.id, alert.prediction.date, alert.canyonId)

    /**
     * Reads the EDF status of the canyons below a dam of the outings planned today (online) and
     * returns those whose reservoir just went into the red zone.
     */
    suspend fun refreshDamAlerts(): List<OutingDamAlert> {
        if (!connectivityObserver.isCurrentlyOnline()) return emptyList()
        return newAlerts(DAM_STATE_KEY, lastDay = 0, concerns = { edfRepository.getReference(it) != null }) { (outing, detail, day) ->
            val status = edfRepository.getStatus(detail.canyon.id).getOrNull()
            when {
                status == null -> Check.Unknown

                status.state != EdfPracticabilityCondition.NOT_APPROPRIATE -> Check.Clear

                else -> Check.Risk(
                    OutingDamAlert(outing, detail.canyon.id, detail.canyon.nom, status.amenagementTitle.ifBlank { status.title }, day),
                )
            }
        }
    }

    /** [alert] was shown: it is not repeated while the reservoir stays in the red zone. */
    suspend fun markDamAlerted(alert: OutingDamAlert) = markAlerted(DAM_STATE_KEY, alert.outing.id, alert.day, alert.canyonId)

    /**
     * Reads the forecast of the canyons of the coming outings (online; it is then kept for the
     * mountains) and returns those for which a storm or heavy rain just appeared on the day.
     */
    suspend fun refreshWeatherAlerts(): List<OutingWeatherAlert> {
        if (!connectivityObserver.isCurrentlyOnline()) return emptyList()
        return newAlerts(WEATHER_STATE_KEY, LAST_ALERTED_DAY) { (outing, detail, _, horizon) ->
            val weather = if (detail.canyon.isForbidden) null else recentWeather(detail)
            if (weather == null) {
                Check.Unknown
            } else {
                val zone = weather.zoneId
                weather.riskDuring(
                    start = LocalDateTime.ofInstant(outing.start, zone),
                    end = LocalDateTime.ofInstant(outing.expectedBack, zone),
                    now = LocalDateTime.now(clock.withZone(zone)),
                )?.let { risk -> Check.Risk(OutingWeatherAlert(outing, detail.canyon.id, detail.canyon.nom, horizon, risk)) }
                    ?: Check.Clear
            }
        }
    }

    /** [alert] was shown: it is not repeated while the forecast stays bad. */
    suspend fun markWeatherAlerted(alert: OutingWeatherAlert) =
        markAlerted(WEATHER_STATE_KEY, alert.outing.id, alert.risk.day, alert.canyonId)

    /** The alarm before leaving and the background job may check at the same time: each colour is told once. */
    private val vigilanceMutex = Mutex()

    /**
     * Reads the vigilance again (online; else the bulletin kept still counts) and gives [publish] what is
     * new for the outings [canTell] accepts now. Yellow is left out when the storm or the rain was told
     * from the forecast already. What [publish] could not show is tried again at the next check.
     */
    suspend fun checkVigilance(canTell: (PlannedOuting) -> Boolean, publish: (OutingVigilanceAlert) -> Boolean) = vigilanceMutex.withLock {
        if (connectivityObserver.isCurrentlyOnline()) vigilanceRepository.refreshIfOlderThan(VIGILANCE_MAX_AGE)
        val now = clock.instant()
        val told = readVigilanceState()
        val weatherTold = readState(WEATHER_STATE_KEY)
        val kept = HashMap<String, StoredVigilance>()
        for (outing in outingRepository.observeAll().first().filter { it.latestBack.isAfter(now) }) {
            val day = outing.dayIn(CanyonVigilance.ZONE)
            val before = told[outing.id.toString()]?.takeIf { it.day == day.toString() }
            if (before != null) kept[outing.id.toString()] = before
            val vigilance = vigilanceRepository.get(outing.canyonIds.distinct()) ?: continue
            val issuedAt = vigilance.bulletin?.issuedAt ?: continue
            val status = vigilance.statusDuring(maxOf(outing.start, now), outing.latestBack, now)
            val warning = (status as? VigilanceStatus.Warned)?.worst ?: continue
            if (before != null && warning.level <= before.level) continue
            val fromForecast = weatherTold[outing.id]?.let { it.day == day.toString() && it.canyonIds.isNotEmpty() } == true
            if (warning.level == VigilanceLevel.YELLOW && fromForecast) continue
            val horizon = ChronoUnit.DAYS.between(LocalDate.now(clock.withZone(CanyonVigilance.ZONE)), day).toInt().coerceAtLeast(0)
            if (canTell(outing) && publish(OutingVigilanceAlert(outing, warning, issuedAt, horizon))) {
                kept[outing.id.toString()] = StoredVigilance(day.toString(), warning.level)
            }
        }
        val payload = json.encodeToString(StoredVigilanceState.serializer(), StoredVigilanceState(kept))
        keyValueDao.put(KeyValueEntity(VIGILANCE_STATE_KEY, payload, updatedAt = clock.millis()))
    }

    private suspend fun readVigilanceState(): Map<String, StoredVigilance> = keyValueDao.get(VIGILANCE_STATE_KEY)
        ?.let { payload -> runCatching { json.decodeFromString(StoredVigilanceState.serializer(), payload) }.getOrNull() }
        ?.outings
        .orEmpty()

    private suspend fun recentWeather(detail: CanyonDetail): CanyonWeather? {
        val oldest = clock.instant().minus(WEATHER_MAX_AGE)
        return weatherRepository.getCachedCanyonWeather(detail.canyon.id)?.takeIf { !it.fetchedAt.isBefore(oldest) }
            ?: weatherRepository.getCanyonWeather(detail).getOrNull()
    }

    /** What was read for a canyon of an outing: a risk to tell, none, or nothing could be read. */
    private sealed interface Check<out T> {
        data object Unknown : Check<Nothing>
        data object Clear : Check<Nothing>
        data class Risk<T>(val alert: T) : Check<T>
    }

    private data class CheckedCanyon(val outing: PlannedOuting, val detail: CanyonDetail, val day: LocalDate, val horizonDays: Int)

    /**
     * The risks [check] finds for the outings from today to [lastDay] days ahead that were not told
     * yet. What is no longer a risk is forgotten, so that it is told again if it returns; what
     * could not be read stays as it was.
     */
    private suspend fun <T> newAlerts(
        stateKey: String,
        lastDay: Int,
        concerns: (Int) -> Boolean = { true },
        check: suspend (CheckedCanyon) -> Check<T>,
    ): List<T> {
        val now = clock.instant()
        val outings = outingRepository.observeAll().first().filter { it.start.isAfter(now) }
        val alerted = readState(stateKey)
        val kept = HashMap<Long, StoredAlerts>()
        val alerts = mutableListOf<T>()
        for (outing in outings) {
            val stillTold = mutableListOf<Int>()
            var day: LocalDate? = null
            for (canyonId in outing.canyonIds.distinct().filter(concerns)) {
                val detail = canyonRepository.getCanyonPreview(canyonId).getOrNull()?.takeIf { it.isLocated } ?: continue
                val zone = detail.zone()
                val outingDay = outing.dayIn(zone)
                val horizon = ChronoUnit.DAYS.between(LocalDate.now(clock.withZone(zone)), outingDay).toInt()
                if (horizon !in 0..lastDay) continue
                day = outingDay
                val wasTold = canyonId in alerted[outing.id]?.takeIf { it.day == outingDay.toString() }?.canyonIds.orEmpty()
                val result = check(CheckedCanyon(outing, detail, outingDay, horizon))
                if (result is Check.Risk && !wasTold) alerts += result.alert
                if (result !is Check.Clear && wasTold) stillTold += canyonId
            }
            if (day != null) kept[outing.id] = StoredAlerts(day.toString(), stillTold)
        }
        writeState(kept, stateKey)
        return alerts
    }

    private suspend fun markAlerted(stateKey: String, outingId: Long, day: LocalDate, canyonId: Int) {
        val state = readState(stateKey).toMutableMap()
        val told = state[outingId]?.takeIf { it.day == day.toString() }?.canyonIds.orEmpty()
        state[outingId] = StoredAlerts(day.toString(), (told + canyonId).distinct())
        writeState(state, stateKey)
    }

    private fun CanyonDetail.zone(): ZoneId {
        val point = geoPoints.firstOrNull { it.type == GeoPointType.PARKING_AMONT } ?: geoPoints.firstOrNull()
        return CanyonTimeZone.of(canyon.pays, point?.latitude, point?.longitude) ?: clock.zone
    }

    private suspend fun readState(key: String): Map<Long, StoredAlerts> = keyValueDao.get(key)
        ?.let { payload -> runCatching { json.decodeFromString(StoredState.serializer(), payload) }.getOrNull() }
        ?.outings
        ?.mapKeys { (id, _) -> id.toLong() }
        .orEmpty()

    private suspend fun writeState(state: Map<Long, StoredAlerts>, key: String) {
        val payload = json.encodeToString(StoredState.serializer(), StoredState(state.mapKeys { (id, _) -> id.toString() }))
        keyValueDao.put(KeyValueEntity(key, payload, updatedAt = clock.millis()))
    }

    @Serializable
    private data class StoredState(val outings: Map<String, StoredAlerts> = emptyMap())

    /** The canyons already told for the outing [day]. */
    @Serializable
    private data class StoredAlerts(val day: String, val canyonIds: List<Int> = emptyList())

    @Serializable
    private data class StoredVigilanceState(val outings: Map<String, StoredVigilance> = emptyMap())

    /** The highest colour told for the outing [day]. */
    @Serializable
    private data class StoredVigilance(val day: String, val level: VigilanceLevel)

    private companion object {
        const val STATE_KEY = "outing.flowAlerts"
        const val DAM_STATE_KEY = "outing.damAlerts"
        const val WEATHER_STATE_KEY = "outing.weatherAlerts"
        const val VIGILANCE_STATE_KEY = "outing.vigilanceAlerts"

        /** Estimates and forecasts go further, but change too much to alert from them earlier. */
        const val LAST_ALERTED_DAY = 2

        /** A file read less than half an hour ago is not read again. */
        val ESTIMATES_MAX_AGE: Duration = Duration.ofMinutes(30)
        val WEATHER_MAX_AGE: Duration = Duration.ofMinutes(45)

        /** Just enough for the alarm and the job started together to ask once. */
        val VIGILANCE_MAX_AGE: Duration = Duration.ofMinutes(1)

        val json = StoredJson.tolerant
    }
}

package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.data.local.user.dao.KeyValueDao
import fr.descentecanyon.app.data.local.user.entity.KeyValueEntity
import fr.descentecanyon.app.data.util.StoredJson
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonTimeZone
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.EdfPracticabilityCondition
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.EdfPracticabilityRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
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

/**
 * Keeps the flow estimates of the planned outings fresh, in the background: the evening before and
 * the morning of an outing, the server's file is read again and kept (the plan shows it offline, in
 * the mountains). When the day of an outing becomes a high-flow risk at one of its canyons, it is
 * told once; the risk falling back re-arms the alert. A forbidden canyon has no estimate, so no such
 * alert. On the day of an outing, the EDF status of the
 * canyons below a dam (Ma Rivière et moi) is read too: the red zone is told the same way.
 */
@Singleton
class OutingEstimateMonitor @Inject constructor(
    private val outingRepository: OutingRepository,
    private val canyonRepository: CanyonRepository,
    private val predictionRepository: DebitPredictionRepository,
    private val edfRepository: EdfPracticabilityRepository,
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
        val now = clock.instant()
        val alerts = mutableListOf<OutingFlowAlert>()
        val outings = outingRepository.observeAll().first().filter { it.start.isAfter(now) }
        val alerted = readState()
        val kept = HashMap<Long, StoredAlerts>()
        for (outing in outings) {
            val flagged = mutableSetOf<Int>()
            var day: LocalDate? = null
            for (canyonId in outing.canyonIds.distinct()) {
                val detail = canyonRepository.getCanyonPreview(canyonId).getOrNull()
                    ?.takeIf { it.isLocated && !it.canyon.isForbidden }
                    ?: continue
                val zone = detail.zone()
                val outingDay = outing.dayIn(zone)
                val horizon = ChronoUnit.DAYS.between(LocalDate.now(clock.withZone(zone)), outingDay).toInt()
                if (horizon !in 0..LAST_ESTIMATED_DAY) continue
                day = outingDay
                val prediction = predictionRepository.getCachedPredictions(canyonId)?.forDate(outingDay) ?: continue
                if (prediction.level != PredictedDebitLevel.HIGH) continue
                flagged += canyonId
                val already = alerted[outing.id]?.takeIf { it.day == outingDay.toString() }?.canyonIds.orEmpty()
                if (canyonId !in already) alerts += OutingFlowAlert(outing, canyonId, detail.canyon.nom, horizon, prediction)
            }
            // Only what is still flagged stays alerted: a risk that falls back is told again if it returns.
            val already = alerted[outing.id]?.takeIf { it.day == day?.toString() }?.canyonIds.orEmpty()
            if (day != null) kept[outing.id] = StoredAlerts(day.toString(), already.intersect(flagged).toList())
        }
        writeState(kept)
        return alerts
    }

    /** [alert] was shown: it is not repeated while the risk stays. */
    suspend fun markAlerted(alert: OutingFlowAlert) {
        val state = readState().toMutableMap()
        val day = alert.prediction.date.toString()
        val current = state[alert.outing.id]?.takeIf { it.day == day }
        state[alert.outing.id] = StoredAlerts(day, (current?.canyonIds.orEmpty() + alert.canyonId).distinct())
        writeState(state)
    }

    /**
     * Reads the EDF status of the canyons below a dam of the outings planned today (online) and
     * returns those whose reservoir just went into the red zone.
     */
    suspend fun refreshDamAlerts(): List<OutingDamAlert> {
        if (!connectivityObserver.isCurrentlyOnline()) return emptyList()
        val now = clock.instant()
        val outings = outingRepository.observeAll().first().filter { it.start.isAfter(now) }
        val alerted = readState(DAM_STATE_KEY)
        val kept = HashMap<Long, StoredAlerts>()
        val alerts = mutableListOf<OutingDamAlert>()
        for (outing in outings) {
            val flagged = mutableSetOf<Int>()
            var day: LocalDate? = null
            for (canyonId in outing.canyonIds.distinct()) {
                if (edfRepository.getReference(canyonId) == null) continue
                val detail = canyonRepository.getCanyonPreview(canyonId).getOrNull() ?: continue
                val zone = detail.zone()
                val outingDay = outing.dayIn(zone)
                if (outingDay != LocalDate.now(clock.withZone(zone))) continue
                day = outingDay
                val status = edfRepository.getStatus(canyonId).getOrNull() ?: continue
                if (status.state != EdfPracticabilityCondition.NOT_APPROPRIATE) continue
                flagged += canyonId
                val already = alerted[outing.id]?.takeIf { it.day == outingDay.toString() }?.canyonIds.orEmpty()
                if (canyonId !in already) {
                    alerts +=
                        OutingDamAlert(outing, canyonId, detail.canyon.nom, status.amenagementTitle.ifBlank { status.title }, outingDay)
                }
            }
            val already = alerted[outing.id]?.takeIf { it.day == day?.toString() }?.canyonIds.orEmpty()
            if (day != null) kept[outing.id] = StoredAlerts(day.toString(), already.intersect(flagged).toList())
        }
        writeState(kept, DAM_STATE_KEY)
        return alerts
    }

    /** [alert] was shown: it is not repeated while the reservoir stays in the red zone. */
    suspend fun markDamAlerted(alert: OutingDamAlert) {
        val state = readState(DAM_STATE_KEY).toMutableMap()
        val day = alert.day.toString()
        val current = state[alert.outing.id]?.takeIf { it.day == day }
        state[alert.outing.id] = StoredAlerts(day, (current?.canyonIds.orEmpty() + alert.canyonId).distinct())
        writeState(state, DAM_STATE_KEY)
    }

    private fun CanyonDetail.zone(): ZoneId {
        val point = geoPoints.firstOrNull { it.type == GeoPointType.PARKING_AMONT } ?: geoPoints.firstOrNull()
        return CanyonTimeZone.of(canyon.pays, point?.latitude, point?.longitude) ?: clock.zone
    }

    private suspend fun readState(key: String = STATE_KEY): Map<Long, StoredAlerts> = keyValueDao.get(key)
        ?.let { payload -> runCatching { json.decodeFromString(StoredState.serializer(), payload) }.getOrNull() }
        ?.outings
        ?.mapKeys { (id, _) -> id.toLong() }
        .orEmpty()

    private suspend fun writeState(state: Map<Long, StoredAlerts>, key: String = STATE_KEY) {
        val payload = json.encodeToString(StoredState.serializer(), StoredState(state.mapKeys { (id, _) -> id.toString() }))
        keyValueDao.put(KeyValueEntity(key, payload, updatedAt = clock.millis()))
    }

    @Serializable
    private data class StoredState(val outings: Map<String, StoredAlerts> = emptyMap())

    /** The canyons already told for the outing [day]. */
    @Serializable
    private data class StoredAlerts(val day: String, val canyonIds: List<Int> = emptyList())

    private companion object {
        const val STATE_KEY = "outing.flowAlerts"
        const val DAM_STATE_KEY = "outing.damAlerts"

        /** The model estimates today and the next two days. */
        const val LAST_ESTIMATED_DAY = 2

        /** A file read less than half an hour ago is not read again. */
        val ESTIMATES_MAX_AGE: Duration = Duration.ofMinutes(30)

        val json = StoredJson.tolerant
    }
}

package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.coroutines.IoDispatcher
import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.AppException
import fr.descentecanyon.app.domain.error.suspendRunCatching
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DebitPredictionInfoSummary
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The estimates of the server's file ([ServerPredictionStore]), with the reliability of each canyon
 * and the dam or intake known on it from the APK ([DebitModelInfoStore]). The file is checked again every [SERVER_CHECK_AFTER], and
 * after [BEHIND_CHECK_AFTER] while a canyon page shows a report the file did not know (the server
 * estimates such a canyon again within a quarter of an hour) or the file kept is an earlier one.
 * The flow of a river shown on a canyon page is read again every [RIVERS_CHECK_AFTER].
 */
@Singleton
class DebitPredictionRepositoryImpl @Inject constructor(
    private val modelInfo: DebitModelInfoStore,
    private val serverPredictions: ServerPredictionStore,
    private val appServer: AppServerRepository,
    private val connectivityObserver: ConnectivityObserver,
    private val clock: Clock,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : DebitPredictionRepository {

    private val backgroundScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    override fun observeEstimates(canyonIds: List<Int>): Flow<Map<Int, CanyonDebitPredictions>> {
        // No estimate for the canyons added in the app yet (no flow report, no checked watershed).
        val ids = canyonIds.distinct().filterNot(AppCanyons::isAppCanyon)
        return keptThenFresh { ids.mapNotNull { id -> server(id)?.let { id to it } }.toMap() }
    }

    override fun observeServerEstimates(canyonIds: List<Int>, date: LocalDate): Flow<Map<Int, DailyDebitPrediction>> {
        val ids = canyonIds.distinct().filterNot(AppCanyons::isAppCanyon)
        return keptThenFresh {
            withContext(ioDispatcher) { suspendRunCatching { serverPredictions.dailyFor(ids, date) }.getOrDefault(emptyMap()) }
        }
    }

    override fun observeUpdates(): Flow<Unit> = serverPredictions.revision.drop(1).map { }

    override suspend fun getCachedPredictions(canyonId: Int): CanyonDebitPredictions? = server(canyonId)

    override suspend fun getModelSummary(): Result<DebitPredictionInfoSummary> = suspendRunCatching {
        modelInfo.getMetricsSummary().copy(liveCheck = withContext(ioDispatcher) { serverPredictions.liveCheck() })
    }

    override suspend fun getPredictions(detail: CanyonDetail): Result<CanyonDebitPredictions> {
        val canyonId = detail.canyon.id
        if (AppCanyons.isAppCanyon(canyonId)) return Result.failure(AppException(AppError.DataUnavailable))
        val kept = server(canyonId)
        val behind = kept == null || kept.isFromCache || isBehind(detail, kept)
        refreshServerEstimates(if (behind) BEHIND_CHECK_AFTER else SERVER_CHECK_AFTER)
        if (withContext(ioDispatcher) { serverPredictions.hasGauge(canyonId) }) {
            inBackground { appServer.refreshRiversIfOlderThan(RIVERS_CHECK_AFTER) }
        }
        return server(canyonId)?.let { Result.success(it) } ?: Result.failure(AppException(AppError.DataUnavailable))
    }

    /**
     * The server's estimate of [canyonId] in the file kept (the reliability from the APK's walk-forward
     * check, the dam or intake from its hand-read list).
     */
    private suspend fun server(canyonId: Int): CanyonDebitPredictions? = withContext(ioDispatcher) {
        suspendRunCatching {
            serverPredictions.predictions(canyonId, modelInfo.getReliability(canyonId))
                ?.copy(flowRegulation = modelInfo.getFlowRegulation(canyonId))
        }.getOrNull()
    }

    /**
     * The page shows a report of a day before today that the file did not know (a report of today is
     * not an input of today's estimate: the model reads the reports up to the day before).
     */
    private suspend fun isBehind(detail: CanyonDetail, predictions: CanyonDebitPredictions): Boolean {
        val zone = runCatching { ZoneId.of(predictions.timezone) }.getOrDefault(ZoneId.of("UTC"))
        val today = LocalDate.now(clock.withZone(zone)).toEpochDay()
        val newest = detail.debits.map { it.date.toEpochDay() }.filter { it < today }.maxOrNull() ?: return false
        val known = withContext(ioDispatcher) { serverPredictions.lastReportDay(detail.canyon.id) }
        return known == null || known < newest
    }

    /**
     * Reads the manifest again when it is older than [maxAge], waiting at most [SERVER_WAIT_MS]: the
     * check goes on in the background and what it brings is told by [observeUpdates].
     */
    private suspend fun refreshServerEstimates(maxAge: Duration) = inBackground { appServer.refreshIfOlderThan(maxAge) }

    private suspend fun inBackground(check: suspend () -> Unit) {
        if (!connectivityObserver.isCurrentlyOnline()) return
        val running = backgroundScope.async { check() }
        withTimeoutOrNull(SERVER_WAIT_MS) { running.await() }
    }

    /** What [read] gives now, then again each time newer estimates are kept, the server being checked meanwhile. */
    private fun <T> keptThenFresh(read: suspend () -> T): Flow<T> = flow {
        val updates = serverPredictions.revision
        val kept = updates.value
        emit(read())
        refreshServerEstimates(SERVER_CHECK_AFTER)
        updates.collect { if (it != kept) emit(read()) }
    }.distinctUntilChanged()

    internal companion object {
        /** The server publishes new estimates four times a day: the manifest is read again after this. */
        val SERVER_CHECK_AFTER: Duration = Duration.ofMinutes(90)

        /** While the file lags behind what the page shows: the server's reports run comes every 15 min. */
        val BEHIND_CHECK_AFTER: Duration = Duration.ofMinutes(5)

        /** The server measures the rivers again every hour. */
        val RIVERS_CHECK_AFTER: Duration = Duration.ofMinutes(30)

        private const val SERVER_WAIT_MS = 5_000L
    }
}

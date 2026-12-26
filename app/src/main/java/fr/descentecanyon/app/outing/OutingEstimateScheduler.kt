package fr.descentecanyon.app.outing

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.data.repository.OutingEstimateMonitor
import fr.descentecanyon.app.data.repository.OutingTracksPrefetcher
import fr.descentecanyon.app.domain.repository.OfflineMapRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Runs [OutingEstimateWorker] every few hours while an outing is planned (the worker reads the
 * server's estimates again and checks the outings of the days estimated, so the evening before and
 * the morning of each), and once right away when the outings change: the estimates are then kept on
 * the phone before leaving. One more run comes [BEFORE_START] before each outing. The shared
 * tracks of the canyons of the outings not over yet are read once the network is there
 * ([OutingTracksWorker]), whenever those canyons change, then again with the estimates, and the
 * base map around them is kept for use without network ([OfflineMapRepository]).
 */
@Singleton
class OutingEstimateScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val outingRepository: OutingRepository,
    private val monitor: OutingEstimateMonitor,
    private val offlineMaps: OfflineMapRepository,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            outingRepository.observeAll()
                .map { outings -> outings.map { Triple(it.id, it.start, it.canyonIds) }.takeIf { monitor.isWatched(outings) } }
                .distinctUntilChanged()
                .collect { upcoming ->
                    schedule(hasUpcoming = upcoming != null)
                    upcoming.orEmpty().forEach { (outingId, start, _) -> scheduleBefore(outingId, start) }
                }
        }
        scope.launch {
            outingRepository.observeAll()
                .map { outings -> OutingTracksPrefetcher.canyonsToKeep(outings, clock.instant()).toSet() }
                .distinctUntilChanged()
                .collect { canyonIds -> if (canyonIds.isNotEmpty()) scheduleTracks() }
        }
        // The base map around the canyons of the outings to come, kept until they are over (MapLibre
        // downloads while the app runs and resumes with the network).
        scope.launch {
            combine(
                outingRepository.observeAll().map { outings -> OutingTracksPrefetcher.canyonsToKeep(outings, clock.instant()).toSet() },
                offlineMaps.observeAvailable(),
            ) { canyonIds, available -> canyonIds.takeIf { available } }
                .distinctUntilChanged()
                .collect { canyonIds -> if (canyonIds != null) offlineMaps.syncOutingCanyons(canyonIds) }
        }
    }

    private fun scheduleTracks() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            TRACKS_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<OutingTracksWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
    }

    /** A last look before leaving. The run of an outing moved or removed since finds nothing new to tell. */
    private fun scheduleBefore(outingId: Long, start: Instant) {
        val delay = Duration.between(clock.instant(), start.minus(BEFORE_START))
        if (delay.isNegative || delay.isZero) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            "$BEFORE_START_WORK_PREFIX$outingId",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<OutingEstimateWorker>()
                .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
    }

    private fun schedule(hasUpcoming: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!hasUpcoming) {
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<OutingEstimateWorker>(PERIODIC_HOURS, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
        runNow()
    }

    /** One run as soon as there is network. */
    fun runNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<OutingEstimateWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
    }

    private companion object {
        /** Every 3 hours: the evening before and the morning of an outing both get a fresh estimate. */
        const val PERIODIC_HOURS = 3L
        const val BACKOFF_MINUTES = 15L
        const val PERIODIC_WORK_NAME = "outing-estimate-refresh"
        const val IMMEDIATE_WORK_NAME = "outing-estimate-refresh-now"
        const val BEFORE_START_WORK_PREFIX = "outing-estimate-before-"

        /** The planned start is the meeting time: before the drive for most outings. */
        val BEFORE_START: Duration = Duration.ofHours(2)
        const val TRACKS_WORK_NAME = "outing-tracks-prefetch"
    }
}

package fr.descentecanyon.app.outing

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import fr.descentecanyon.app.data.repository.OutingEstimateMonitor
import fr.descentecanyon.app.data.repository.OutingTracksPrefetcher
import fr.descentecanyon.app.domain.error.suspendRunCatching
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.notifications.AppNotificationPublisher
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Computes again the flow estimates of the outings planned in the next days (see
 * [OutingEstimateMonitor]) and tells the user when the day of one becomes a high-flow risk, or when
 * the reservoir above one of its canyons goes into EDF's red zone on the day, or when a storm or
 * heavy rain appears in the forecast of the day. At night the alert waits for the next run, after
 * seven, unless the group leaves soon ([OutingQuietHours]). Météo-France's vigilance is checked too
 * ([OutingVigilanceCheck]). The shared tracks of their canyons are read again along the way when they
 * are old ([OutingTracksPrefetcher]).
 */
class OutingEstimateWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(applicationContext, OutingEstimateEntryPoint::class.java)
        // A bonus that never fails the estimates.
        suspendRunCatching { entryPoint.outingTracksPrefetcher().refresh() }
        val monitor = entryPoint.outingEstimateMonitor()
        val alerts = runCatching { monitor.refresh() }.getOrElse { return Result.retry() }
        val damAlerts = runCatching { monitor.refreshDamAlerts() }.getOrDefault(emptyList())
        val weatherAlerts = runCatching { monitor.refreshWeatherAlerts() }.getOrDefault(emptyList())
        val publisher = entryPoint.appNotificationPublisher()
        alerts.filter { OutingQuietHours.canTell(it.outing) }.forEach { if (publisher.publishOutingFlowAlert(it)) monitor.markAlerted(it) }
        damAlerts.filter {
            OutingQuietHours.canTell(it.outing)
        }.forEach { if (publisher.publishOutingDamAlert(it)) monitor.markDamAlerted(it) }
        weatherAlerts.filter {
            OutingQuietHours.canTell(it.outing)
        }.forEach { if (publisher.publishOutingWeatherAlert(it)) monitor.markWeatherAlerted(it) }
        // After the forecast: a storm it told already is not said again in yellow.
        runCatching { entryPoint.outingVigilanceCheck().run() }
        return Result.success()
    }
}

/** When an outing may be told of: not at night, but shortly before leaving at any hour. */
internal object OutingQuietHours {
    private val BEFORE_LEAVING: Duration = Duration.ofHours(3)
    private val QUIET_FROM: LocalTime = LocalTime.of(22, 0)
    private val QUIET_UNTIL: LocalTime = LocalTime.of(7, 0)

    fun canTell(outing: PlannedOuting, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        val time = now.toLocalTime()
        val isNight = time.isBefore(QUIET_UNTIL) || !time.isBefore(QUIET_FROM)
        return !isNight || !(outing.departure ?: outing.start).isAfter(now.toInstant().plus(BEFORE_LEAVING))
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface OutingEstimateEntryPoint {
    fun outingEstimateMonitor(): OutingEstimateMonitor
    fun appNotificationPublisher(): AppNotificationPublisher
    fun outingTracksPrefetcher(): OutingTracksPrefetcher
    fun outingVigilanceCheck(): OutingVigilanceCheck
}

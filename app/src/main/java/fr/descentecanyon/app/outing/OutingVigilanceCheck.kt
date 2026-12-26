package fr.descentecanyon.app.outing

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.data.repository.OutingEstimateMonitor
import fr.descentecanyon.app.notifications.AppNotificationPublisher
import fr.descentecanyon.app.ui.common.needsExactAlarmPermission
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tells the user when Météo-France's vigilance is above green during a planned outing: the evening
 * before with the other checks ([OutingEstimateWorker]), then at the alarms set before leaving
 * ([OutingReminderScheduler]).
 *
 * Only with "Alarms and reminders" allowed (the user's choice, 2026-12-26): a job alone can wait for
 * hours while the phone sleeps, and a check that may not come is worse than none.
 */
@Singleton
class OutingVigilanceCheck @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val monitor: OutingEstimateMonitor,
    private val publisher: AppNotificationPublisher,
) {
    suspend fun run() {
        if (context.needsExactAlarmPermission()) return
        monitor.checkVigilance(canTell = { OutingQuietHours.canTell(it) }, publish = publisher::publishOutingVigilanceAlert)
    }
}

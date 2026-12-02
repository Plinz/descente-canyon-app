package fr.descentecanyon.app.domain.model

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToLong

data class CanyonEdfPracticability(
    val practicabilityId: Long,
    val title: String,
    val amenagementTitle: String,
    val sourceUrl: String,
    val state: EdfPracticabilityCondition,
    val lastSample: EdfPracticabilitySample? = null,
    val thresholds: List<EdfPracticabilityThreshold> = emptyList(),
    val description: String? = null,
    val hasPublishedEventInProgress: Boolean = false,
    /** The reservoir level of the last day (EDF publishes one value per hour), oldest first. */
    val samples: List<EdfPracticabilitySample> = emptyList(),
) {
    /** Level from which EDF puts the canyon in the red zone (risk of spill within 4 hours). */
    val redThreshold: Double?
        get() = thresholds.firstOrNull { it.condition == EdfPracticabilityCondition.NOT_APPROPRIATE }?.min
            ?: thresholds.firstOrNull { it.condition == EdfPracticabilityCondition.APPROPRIATE }?.max

    /** How the reservoir moves towards the red threshold, when the last day of levels allows it. */
    val trend: EdfReservoirTrend?
        get() = EdfReservoirTrend.of(samples, redThreshold)
}

/**
 * The reservoir level against EDF's red threshold: [marginMeters] below it (negative above), the
 * change over the last [TREND_HOURS] hours and, while it rises, when the threshold would be reached
 * at that rate ([redReachedAt], only within [PROJECTION_HOURS]: a straight line says little beyond).
 * A projection, not a forecast: on the 2020-2026 levels of the four Pyrenean dams it foresaw about
 * half of the entries into the red zone, one alert in two being followed by one.
 */
data class EdfReservoirTrend(
    val level: Double,
    val measuredAt: Instant,
    val marginMeters: Double,
    val changeMeters: Double,
    val changeHours: Double,
    val redReachedAt: Instant?,
) {
    val metersPerHour: Double get() = changeMeters / changeHours
    val isRising: Boolean get() = changeMeters >= MOVE_METERS
    val isFalling: Boolean get() = changeMeters <= -MOVE_METERS

    companion object {
        const val TREND_HOURS = 6L
        const val PROJECTION_HOURS = 12L

        /** Smaller changes over the trend window are read as a steady level. */
        const val MOVE_METERS = 0.05

        fun of(samples: List<EdfPracticabilitySample>, redThreshold: Double?): EdfReservoirTrend? {
            if (redThreshold == null) return null
            val measured = samples.filter { it.value != null }.sortedBy { it.recordedAt }
            val last = measured.lastOrNull() ?: return null
            val cutoff = last.recordedAt.minus(Duration.ofHours(TREND_HOURS))
            // The newest level at least the trend window old, else the oldest one of the day.
            val start = measured.lastOrNull { !it.recordedAt.isAfter(cutoff) } ?: measured.first()
            val hours = Duration.between(start.recordedAt, last.recordedAt).toMinutes() / 60.0
            if (start === last || hours < 1.0) return null
            val level = last.value ?: return null
            val change = level - (start.value ?: return null)
            val margin = redThreshold - level
            val rate = change / hours
            val reachedAt = if (margin > 0 && change >= MOVE_METERS && rate > 0 && margin / rate <= PROJECTION_HOURS) {
                last.recordedAt.plusSeconds((margin / rate * 3600).roundToLong())
            } else {
                null
            }
            return EdfReservoirTrend(level, last.recordedAt, margin, change, hours, reachedAt)
        }
    }
}

data class EdfPracticabilityReference(val practicabilityId: Long, val sourceUrl: String)

data class EdfPracticabilitySample(val value: Double?, val recordedAt: Instant, val condition: EdfPracticabilityCondition)

data class EdfPracticabilityThreshold(val condition: EdfPracticabilityCondition, val min: Double?, val max: Double?)

enum class EdfPracticabilityCondition {
    APPROPRIATE,
    NOT_APPROPRIATE,
    NOT_INTERPRETED,
    UNKNOWN,
}

package fr.descentecanyon.app.domain.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

data class CanyonWeather(
    val target: WeatherTarget,
    val timezone: String,
    val fetchedAt: Instant,
    /** From [PAST_HOURS] hours before the download to [FORECAST_HOURS] hours after. */
    val hourly: List<HourlyPrecipitation> = emptyList(),
    /** Today and the next days. */
    val daily: List<DailyWeather> = emptyList(),
    /** True when the network was unavailable and the last forecast downloaded is shown. */
    val isFromCache: Boolean = false,
) {
    /** Time zone of the weather point, which the hourly and daily times are expressed in. */
    val zoneId: ZoneId get() = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneOffset.UTC)

    /**
     * Rain of the last [PAST_HOURS] hours and of the next [FORECAST_HOURS] ones around [now]. An
     * hourly value is the rain of the hour before its time, so the hour ending at [now] is past.
     * A forecast read from the cache covers fewer coming hours.
     */
    fun rainAround(now: LocalDateTime): RainOutlook {
        val currentHour = now.truncatedTo(ChronoUnit.HOURS)
        val sorted = hourly.sortedBy { it.dateTime }
        return RainOutlook(
            past = sorted.filter { !it.dateTime.isAfter(currentHour) }.takeLast(PAST_HOURS),
            next = sorted.filter { it.dateTime.isAfter(currentHour) }.take(FORECAST_HOURS),
        )
    }

    /** Forecast of [date], if it is still covered. */
    fun dayOf(date: LocalDate): DailyWeather? = daily.firstOrNull { it.date == date }

    /** Downloaded less than [FRESH_FOR] before [now]: an older forecast is not shown to decide on an outing. */
    fun isFresh(now: Instant): Boolean = !fetchedAt.isBefore(now.minus(FRESH_FOR))

    /**
     * Next thunderstorm after [now]: the hourly forecast (48 hours) gives its time, the daily one
     * the later days, and the end of the day the hourly one stops in. A storm of today that is
     * already over is not announced.
     */
    fun nextThunderstorm(now: LocalDateTime): ThunderstormForecast? {
        val stormHour = hourly.firstOrNull {
            it.dateTime.isAfter(now) && WeatherCondition.fromWmoCode(it.weatherCode) == WeatherCondition.THUNDERSTORM
        }
        if (stormHour != null) return ThunderstormForecast(stormHour.dateTime.toLocalDate(), stormHour.dateTime.toLocalTime())
        val hourlyEnd = hourly.maxOfOrNull { it.dateTime }
        val today = now.toLocalDate()
        val stormDay = daily.firstOrNull { day ->
            day.condition == WeatherCondition.THUNDERSTORM && when {
                hourlyEnd == null -> day.date.isAfter(today)

                day.date.isAfter(hourlyEnd.toLocalDate()) -> true

                // The hourly forecast stops during that day, and its storm is not in the hours covered.
                day.date == hourlyEnd.toLocalDate() -> hourlyEnd.hour < LAST_HOUR && !day.date.isBefore(today) && !hasStormHour(day.date)

                else -> false
            }
        }
        return stormDay?.let { ThunderstormForecast(it.date, null) }
    }

    private fun hasStormHour(date: LocalDate): Boolean = hourly.any {
        it.dateTime.toLocalDate() == date && WeatherCondition.fromWmoCode(it.weatherCode) == WeatherCondition.THUNDERSTORM
    }

    /**
     * What the forecast of the day of an outing, from [start] to [end], threatens it with: a storm
     * up to its end (at any time of the day when the hourly forecast does not go that far), or
     * heavy rain over the day. Null when nothing does.
     */
    fun riskDuring(start: LocalDateTime, end: LocalDateTime, now: LocalDateTime): WeatherRisk? {
        val day = start.toLocalDate()
        val from = maxOf(now, day.atStartOfDay())
        val stormHour = hourly.firstOrNull {
            !it.dateTime.isBefore(from) && !it.dateTime.isAfter(end) &&
                WeatherCondition.fromWmoCode(it.weatherCode) == WeatherCondition.THUNDERSTORM
        }
        val isCovered = hourly.any { !it.dateTime.isBefore(end) }
        val storm = when {
            stormHour != null -> ThunderstormForecast(day, stormHour.dateTime.toLocalTime())
            !isCovered && dayOf(day)?.condition == WeatherCondition.THUNDERSTORM -> ThunderstormForecast(day, null)
            else -> null
        }
        val rain = dayOf(day)?.precipitationSumMm?.takeIf { it >= HEAVY_RAIN_DAY_MM }
        return if (storm == null && rain == null) null else WeatherRisk(day, storm, rain)
    }

    /**
     * First day from [from] whose forecast rain reaches [HEAVY_RAIN_DAY_MM]: enough to raise the flow
     * of most canyons well beyond what the reports of the previous days suggest.
     */
    fun firstHeavyRainDay(from: LocalDate): DailyWeather? = daily
        .filter { !it.date.isBefore(from) }
        .sortedBy { it.date }
        .firstOrNull { (it.precipitationSumMm ?: 0.0) >= HEAVY_RAIN_DAY_MM }

    companion object {
        const val PAST_HOURS = 72
        const val FORECAST_HOURS = 48

        /** Days of the daily forecast, today included: a later day gets its forecast this many days before. */
        const val FORECAST_DAYS = 6

        /** Daily rain from which the forecast is called heavy. */
        const val HEAVY_RAIN_DAY_MM = 20.0

        /** Age past which a forecast kept on the device no longer tells the day ahead. */
        val FRESH_FOR: Duration = Duration.ofHours(24)

        private const val LAST_HOUR = 23
    }
}

/** Hourly rain before and after now, oldest first. */
data class RainOutlook(val past: List<HourlyPrecipitation>, val next: List<HourlyPrecipitation>) {
    /** The rain of the hours that have a value: at least that much when some have none. */
    val pastTotalMm: Double get() = past.sumOf { it.precipitationMm ?: 0.0 }
    val nextTotalMm: Double get() = next.sumOf { it.precipitationMm ?: 0.0 }

    /** Highest chance of rain over the coming hours, when the forecast gives one. */
    val maxProbabilityPercent: Int? get() = next.mapNotNull { it.precipitationProbabilityPercent }.maxOrNull()

    val hours: List<HourlyPrecipitation> get() = past + next
}

/** The storm and the heavy rain (mm over the day) forecast for the [day] of an outing, one of them at least. */
data class WeatherRisk(val day: LocalDate, val storm: ThunderstormForecast?, val heavyRainMm: Double?)

/** A forecast thunderstorm: its day, and its time when the hourly forecast covers it. */
data class ThunderstormForecast(val date: LocalDate, val time: LocalTime?)

/** Daily forecast at the weather point of a canyon. */
data class DailyWeather(
    val date: LocalDate,
    val weatherCode: Int? = null,
    val precipitationSumMm: Double? = null,
    val precipitationProbabilityMaxPercent: Int? = null,
    val temperatureMaxC: Double? = null,
    val temperatureMinC: Double? = null,
    val sunrise: LocalTime? = null,
    val sunset: LocalTime? = null,
) {
    val condition: WeatherCondition get() = WeatherCondition.fromWmoCode(weatherCode)
}

/** Groups of WMO weather interpretation codes (as returned by Open-Meteo). */
enum class WeatherCondition {
    CLEAR,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    DRIZZLE,
    RAIN,
    SNOW,
    THUNDERSTORM,
    UNKNOWN,
    ;

    companion object {
        fun fromWmoCode(code: Int?): WeatherCondition = when (code) {
            null -> UNKNOWN
            0 -> CLEAR
            1, 2 -> PARTLY_CLOUDY
            3 -> CLOUDY
            45, 48 -> FOG
            in 51..57 -> DRIZZLE
            in 61..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> THUNDERSTORM
            else -> UNKNOWN
        }
    }
}

data class WeatherTarget(val latitude: Double, val longitude: Double, val source: WeatherLocationSource)

enum class WeatherLocationSource {
    WATERSHED_CENTER,
    ENTRY,
    UPSTREAM_PARKING,
    EXIT,
    DOWNSTREAM_PARKING,
    REMARKABLE_POINT,
    ESCAPE,
    UNKNOWN,
}

data class HourlyPrecipitation(
    val dateTime: LocalDateTime,
    /** Null when the forecast has no value for that hour: unknown, not dry. */
    val precipitationMm: Double?,
    val rainMm: Double? = null,
    val showersMm: Double? = null,
    val precipitationProbabilityPercent: Int? = null,
    val weatherCode: Int? = null,
)

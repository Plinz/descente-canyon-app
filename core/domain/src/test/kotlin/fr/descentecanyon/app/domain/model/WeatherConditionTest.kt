package fr.descentecanyon.app.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeatherConditionTest {

    @Test
    fun `wmo codes are grouped`() {
        assertEquals(WeatherCondition.CLEAR, WeatherCondition.fromWmoCode(0))
        assertEquals(WeatherCondition.PARTLY_CLOUDY, WeatherCondition.fromWmoCode(2))
        assertEquals(WeatherCondition.FOG, WeatherCondition.fromWmoCode(48))
        assertEquals(WeatherCondition.DRIZZLE, WeatherCondition.fromWmoCode(53))
        assertEquals(WeatherCondition.RAIN, WeatherCondition.fromWmoCode(81))
        assertEquals(WeatherCondition.SNOW, WeatherCondition.fromWmoCode(86))
        assertEquals(WeatherCondition.THUNDERSTORM, WeatherCondition.fromWmoCode(96))
        assertEquals(WeatherCondition.UNKNOWN, WeatherCondition.fromWmoCode(null))
        assertEquals(WeatherCondition.UNKNOWN, WeatherCondition.fromWmoCode(42))
    }

    @Test
    fun `the first stormy day and the storm hours of the next 24 hours are found`() {
        val now = LocalDateTime.of(2026, 7, 14, 10, 0)
        val weather = CanyonWeather(
            target = WeatherTarget(45.0, 6.0, WeatherLocationSource.ENTRY),
            timezone = "Europe/Paris",
            fetchedAt = Instant.EPOCH,
            hourly = listOf(
                HourlyPrecipitation(now.minusHours(1), 0.0, weatherCode = 95),
                HourlyPrecipitation(now.plusHours(5), 4.0, weatherCode = 95),
                HourlyPrecipitation(now.plusHours(30), 4.0, weatherCode = 99),
            ),
            daily = listOf(
                DailyWeather(LocalDate.of(2026, 7, 14), weatherCode = 3),
                DailyWeather(LocalDate.of(2026, 7, 15), weatherCode = 95),
                DailyWeather(LocalDate.of(2026, 7, 16), weatherCode = 61),
                DailyWeather(LocalDate.of(2026, 7, 17), weatherCode = 96),
            ),
        )

        // The storm of 09:00 is over; the next one is at 15:00.
        assertEquals(ThunderstormForecast(LocalDate.of(2026, 7, 14), LocalTime.of(15, 0)), weather.nextThunderstorm(now))
        // Beyond the hourly range (here today only), the daily forecast gives the day.
        assertEquals(
            ThunderstormForecast(LocalDate.of(2026, 7, 15), null),
            weather.copy(hourly = weather.hourly.take(1)).nextThunderstorm(now),
        )
        // The hourly forecast covers the whole of tomorrow without storm: the daily storm of tomorrow is ignored.
        assertEquals(
            ThunderstormForecast(LocalDate.of(2026, 7, 17), null),
            weather.copy(hourly = listOf(HourlyPrecipitation(now.plusHours(37), 1.0, weatherCode = 3))).nextThunderstorm(now),
        )
        assertNull(weather.copy(hourly = emptyList(), daily = weather.daily.take(1)).nextThunderstorm(now))
        assertNull(weather.dayOf(LocalDate.of(2026, 7, 20)))
    }

    @Test
    fun `a storm later in the day the hourly forecast stops in is not lost`() {
        val now = LocalDateTime.of(2026, 7, 14, 10, 0)
        val dayAfter = LocalDate.of(2026, 7, 16)
        val dry = (1L..48L).map { HourlyPrecipitation(now.plusHours(it), 0.0, weatherCode = 3) }
        val weather = forecast(dry, DailyWeather(dayAfter, weatherCode = 95))

        // The hourly forecast stops at 10:00 of that day.
        assertEquals(ThunderstormForecast(dayAfter, null), weather.nextThunderstorm(now))
        // The storm of today was at 09:00 and is over: the daily code of today is that storm.
        val over = forecast(listOf(HourlyPrecipitation(now.minusHours(1), 3.0, weatherCode = 95)), DailyWeather(now.toLocalDate(), 95))
        assertNull(over.nextThunderstorm(now))
    }

    @Test
    fun `the risk of an outing is its storm up to the end, or the heavy rain of its day`() {
        val now = LocalDateTime.of(2026, 7, 14, 10, 0)
        val tomorrow = LocalDate.of(2026, 7, 15)
        fun outingRisk(weather: CanyonWeather) = weather.riskDuring(tomorrow.atTime(9, 0), tomorrow.atTime(15, 0), now)
        fun hours(stormAt: Int?) = (1L..48L).map { now.plusHours(it) }.map {
            HourlyPrecipitation(it, 0.0, weatherCode = if (it == stormAt?.let { hour -> tomorrow.atTime(hour, 0) }) 95 else 3)
        }

        val storm = checkNotNull(outingRisk(forecast(hours(stormAt = 14), DailyWeather(tomorrow, weatherCode = 95))))
        assertEquals(ThunderstormForecast(tomorrow, LocalTime.of(14, 0)), storm.storm)
        assertNull(storm.heavyRainMm)
        // In the evening, once the outing is over.
        assertNull(outingRisk(forecast(hours(stormAt = 21), DailyWeather(tomorrow, weatherCode = 95))))
        // No hourly forecast that far: the day is all that is known.
        val daily = checkNotNull(outingRisk(forecast(emptyList(), DailyWeather(tomorrow, weatherCode = 95))))
        assertEquals(ThunderstormForecast(tomorrow, null), daily.storm)

        val rain = checkNotNull(outingRisk(forecast(hours(stormAt = null), DailyWeather(tomorrow, 63, precipitationSumMm = 32.0))))
        assertNull(rain.storm)
        assertEquals(32.0, checkNotNull(rain.heavyRainMm), 1e-9)
        assertNull(outingRisk(forecast(hours(stormAt = null), DailyWeather(tomorrow, 61, precipitationSumMm = 6.0))))
    }

    private fun forecast(hourly: List<HourlyPrecipitation>, day: DailyWeather) = CanyonWeather(
        target = WeatherTarget(45.0, 6.0, WeatherLocationSource.ENTRY),
        timezone = "Europe/Paris",
        fetchedAt = Instant.EPOCH,
        hourly = hourly,
        daily = listOf(day),
    )
}

package fr.descentecanyon.app.data.remote.weather

import fr.descentecanyon.app.data.network.ApiHttpClient
import fr.descentecanyon.app.domain.model.CanyonWeather
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Singleton
open class OpenMeteoRemoteSource @Inject constructor(private val httpClient: ApiHttpClient) {

    companion object {
        private const val FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
        private const val FORECAST_DAILY_VARIABLES =
            "weather_code,precipitation_sum,precipitation_probability_max,temperature_2m_max,temperature_2m_min,sunrise,sunset"
    }

    open suspend fun fetchForecast(latitude: Double, longitude: Double): OpenMeteoForecastDto {
        val url = FORECAST_URL.withQuery(
            "latitude" to latitude,
            "longitude" to longitude,
            "hourly" to "precipitation,rain,showers,precipitation_probability,weather_code",
            "past_hours" to CanyonWeather.PAST_HOURS,
            // The current hour comes first and is already past: its value is the rain of the hour before.
            "forecast_hours" to CanyonWeather.FORECAST_HOURS + 1,
            "daily" to FORECAST_DAILY_VARIABLES,
            "forecast_days" to CanyonWeather.FORECAST_DAYS,
            "timezone" to "auto",
        )
        return httpClient.getJson(url, OpenMeteoForecastDto.serializer())
    }

    private fun String.withQuery(vararg parameters: Pair<String, Any>): HttpUrl = toHttpUrl().newBuilder()
        .apply { parameters.forEach { (name, value) -> addQueryParameter(name, value.toString()) } }
        .build()
}

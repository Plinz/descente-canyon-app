package fr.descentecanyon.app.data.remote.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The daily values of the weather card's forecast ([OpenMeteoForecastDto.daily]). */
@Serializable
data class DailyForecastDto(
    val time: List<String> = emptyList(),
    @SerialName("precipitation_sum")
    val precipitationSum: List<Double?> = emptyList(),
    @SerialName("temperature_2m_min")
    val temperature2mMin: List<Double?> = emptyList(),
    @SerialName("temperature_2m_max")
    val temperature2mMax: List<Double?> = emptyList(),
    @SerialName("weather_code")
    val weatherCode: List<Int?> = emptyList(),
    @SerialName("precipitation_probability_max")
    val precipitationProbabilityMax: List<Int?> = emptyList(),
    val sunrise: List<String?> = emptyList(),
    val sunset: List<String?> = emptyList(),
)

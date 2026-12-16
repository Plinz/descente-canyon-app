package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DailyWeather
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.WeatherLocationSource
import fr.descentecanyon.app.domain.model.WeatherTarget
import java.time.Clock
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutingStateBuilderTest {

    private val now = DAY.atTime(8, 5).atZone(PARIS).toInstant()
    private val clock = Clock.fixed(now, PARIS)
    private val canyon = detail(42, point(GeoPointType.PARKING_AMONT, 43.95))
    private val choices = OutingChoices(DAY, LocalTime.of(8, 0))
    private val sources = OutingSources(canyon = canyon, isLoading = false, savedResolved = true)

    @Test
    fun `the plan loads until the canyon, the choices and the kept outing are read`() {
        assertTrue(build(null, sources).isLoading)
        assertTrue(build(choices, sources.copy(savedResolved = false)).isLoading)
        assertTrue(build(choices, sources.copy(isLoading = true)).isLoading)
        assertFalse(build(choices, sources).isLoading)
    }

    @Test
    fun `without every duration of the sheet, the return is eight hours after leaving the car`() {
        val state = build(choices, sources.copy(canyon = detail(42, descent = null)))

        val back = state.schedule!!.walkStart.plus(Duration.ofHours(8))
        assertEquals(back, state.expectedBack)
        assertEquals(back, state.latestBack)
        assertEquals(back.plusHours(2), state.alertAt)
        assertEquals(state.alertAt!!.atZone(PARIS).toInstant(), state.toPlannedOuting()!!.alertAt)
    }

    @Test
    fun `no times are computed before the sheets of every canyon are read`() {
        val chained = choices.copy(nextCanyons = listOf(NextCanyon(43, "Aval")))

        val waiting = build(chained, sources)
        assertNull(waiting.schedule)
        assertFalse(waiting.isPlanReady)
        assertNull(waiting.toPlannedOuting())

        // A sheet that could not be read does not block the plan.
        assertNotNull(build(chained, sources.copy(nextDetails = mapOf(43 to null))).schedule)
    }

    @Test
    fun `a forecast too old no longer tells the day`() {
        val sunset = LocalTime.of(19, 0)
        fun weather(age: Duration) = CanyonWeather(
            target = WeatherTarget(43.95, 6.9, WeatherLocationSource.ENTRY),
            timezone = "Europe/Paris",
            fetchedAt = now.minus(age),
            daily = listOf(DailyWeather(date = DAY, sunset = sunset)),
        )

        assertEquals(sunset, build(choices, sources.copy(weather = weather(Duration.ofHours(1)))).sunset)
        val stale = build(choices, sources.copy(weather = weather(Duration.ofDays(3))))
        assertNull(stale.dayWeather)
        assertNotNull(stale.sunset)
        assertFalse(sunset == stale.sunset)
    }

    @Test
    fun `the zone is the canyon's, else its forecast's, else the phone's`() {
        val reunion = ZoneId.of("Indian/Reunion")
        val forecast =
            CanyonWeather(target = WeatherTarget(43.95, 6.9, WeatherLocationSource.ENTRY), timezone = "Asia/Tokyo", fetchedAt = now)

        assertEquals(reunion, OutingSources(zone = reunion, weather = forecast).zoneIn(clock))
        assertEquals(ZoneId.of("Asia/Tokyo"), OutingSources(weather = forecast).zoneIn(clock))
        assertEquals(PARIS, OutingSources(weather = forecast.copy(timezone = "nowhere")).zoneIn(clock))
    }

    @Test
    fun `a forbidden canyon has no flow estimate`() {
        val estimate = DailyDebitPrediction(
            date = DAY,
            horizonDays = 0,
            level = PredictedDebitLevel.MEDIUM,
            probabilities = emptyMap(),
            highThreshold = 0.3,
            ordinalLevel = NiveauDebit.CORRECT,
        )
        val predictions = CanyonDebitPredictions(timezone = "Europe/Paris", predictions = listOf(estimate), computedAt = now)
        val forbidden = canyon.copy(canyon = canyon.canyon.copy(isForbidden = true))

        assertEquals(estimate, build(choices, sources.copy(predictions = predictions)).estimate)
        assertNull(build(choices, sources.copy(canyon = forbidden, predictions = predictions)).estimate)
    }

    private fun build(choices: OutingChoices?, sources: OutingSources) = buildOutingState(42, choices, sources, clock)
}

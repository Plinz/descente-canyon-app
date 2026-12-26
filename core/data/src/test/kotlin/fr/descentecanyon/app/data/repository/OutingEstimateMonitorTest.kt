package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonEdfPracticability
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DailyWeather
import fr.descentecanyon.app.domain.model.EdfPracticabilityCondition
import fr.descentecanyon.app.domain.model.EdfPracticabilityReference
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.VigilanceBulletin
import fr.descentecanyon.app.domain.model.VigilanceDepartment
import fr.descentecanyon.app.domain.model.VigilanceLevel
import fr.descentecanyon.app.domain.model.VigilancePhenomenon
import fr.descentecanyon.app.domain.model.VigilanceWarning
import fr.descentecanyon.app.domain.model.WeatherLocationSource
import fr.descentecanyon.app.domain.model.WeatherTarget
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.EdfPracticabilityRepository
import fr.descentecanyon.app.domain.repository.OutingRepository
import fr.descentecanyon.app.domain.repository.VigilanceRepository
import fr.descentecanyon.app.domain.repository.WeatherRepository
import fr.descentecanyon.app.testutil.InMemoryKeyValueDao
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutingEstimateMonitorTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val clock = Clock.fixed(Instant.parse("2026-07-14T17:00:00Z"), zone)
    private val tomorrow = LocalDate.of(2026, 7, 15)
    private val outing = PlannedOuting(
        canyonId = 42,
        canyonName = "Riolan",
        start = tomorrow.atTime(9, 0).atZone(zone).toInstant(),
        expectedBack = tomorrow.atTime(15, 0).atZone(zone).toInstant(),
        alertAt = tomorrow.atTime(19, 0).atZone(zone).toInstant(),
        id = 5,
    )
    private val outings = MutableStateFlow(listOf(outing))
    private val outingRepository = mockk<OutingRepository> { every { observeAll() } returns outings }
    private val canyonRepository = mockk<CanyonRepository> { coEvery { getCanyonPreview(42) } returns Result.success(detail()) }
    private var level = PredictedDebitLevel.HIGH
    private val predictionRepository = mockk<DebitPredictionRepository> {
        coEvery { getCachedPredictions(42) } answers { predictions(level) }
    }
    private var edfState = EdfPracticabilityCondition.NOT_APPROPRIATE
    private val edfRepository = mockk<EdfPracticabilityRepository> {
        every { getReference(any()) } returns null
        every { getReference(42) } returns EdfPracticabilityReference(40746705L, "https://mariviereetmoi.edf.fr")
        coEvery { getStatus(42) } answers {
            Result.success(CanyonEdfPracticability(40746705L, "Canyon d'Ossoue", "Lac d'Ossoue", "https://mariviereetmoi.edf.fr", edfState))
        }
    }
    private var weatherCode = 95
    private var isWeatherReadable = true
    private val weatherRepository = mockk<WeatherRepository> {
        coEvery { getCachedCanyonWeather(42) } returns null
        coEvery { getCanyonWeather(any()) } answers { if (isWeatherReadable) Result.success(weather()) else Result.failure(IOException()) }
    }
    private val storm = VigilanceWarning(
        VigilancePhenomenon.STORM,
        VigilanceLevel.YELLOW,
        "Alpes-Maritimes",
        from = tomorrow.atTime(13, 0).atZone(zone).toInstant(),
        until = tomorrow.atTime(20, 0).atZone(zone).toInstant(),
    )
    private var warnings = listOf(storm)
    private val vigilanceRepository = mockk<VigilanceRepository> {
        coEvery { refreshIfOlderThan(any()) } returns Result.success(Unit)
        coEvery { get(listOf(42)) } answers {
            CanyonVigilance(
                listOf(VigilanceDepartment("Alpes-Maritimes", "https://vigilance.meteofrance.fr/fr")),
                VigilanceBulletin(
                    issuedAt = Instant.parse("2026-07-14T14:00:00Z"),
                    from = Instant.parse("2026-07-14T14:00:00Z"),
                    until = Instant.parse("2026-07-15T22:00:00Z"),
                    warnings = warnings,
                ),
            )
        }
    }
    private val told = mutableListOf<OutingVigilanceAlert>()

    private suspend fun toldNow(canTell: Boolean = true, isShown: Boolean = true): List<OutingVigilanceAlert> {
        told.clear()
        monitor.checkVigilance(canTell = { canTell }, publish = { told.add(it) && isShown })
        return told.toList()
    }
    private val appServer = mockk<AppServerRepository> { coEvery { refreshIfOlderThan(any()) } returns Result.success(Unit) }
    private val online = mockk<ConnectivityObserver> { every { isCurrentlyOnline() } returns true }
    private val monitor =
        OutingEstimateMonitor(
            outingRepository,
            canyonRepository,
            predictionRepository,
            edfRepository,
            weatherRepository,
            vigilanceRepository,
            appServer,
            InMemoryKeyValueDao(),
            online,
            clock,
        )

    @Test
    fun `a high-flow risk on the day of an outing is told once, from the server's file read again`() = runTest {
        val alerts = monitor.refresh()

        assertEquals(1, alerts.size)
        assertEquals(1, alerts.single().horizonDays)
        assertEquals("Riolan", alerts.single().canyonName)
        coVerify { appServer.refreshIfOlderThan(any()) }

        monitor.markAlerted(alerts.single())
        assertTrue(monitor.refresh().isEmpty())
    }

    @Test
    fun `a forbidden canyon has no estimate, so no high-flow alert`() = runTest {
        val open = detail()
        coEvery { canyonRepository.getCanyonPreview(42) } returns
            Result.success(open.copy(canyon = open.canyon.copy(isForbidden = true)))

        assertTrue(monitor.refresh().isEmpty())
    }

    @Test
    fun `a risk that falls back is told again when it returns`() = runTest {
        monitor.markAlerted(monitor.refresh().single())
        level = PredictedDebitLevel.MEDIUM
        assertTrue(monitor.refresh().isEmpty())

        level = PredictedDebitLevel.HIGH
        assertEquals(1, monitor.refresh().size)
    }

    @Test
    fun `outings beyond the days estimated or already started are left out`() = runTest {
        outings.value = listOf(
            outing.copy(id = 6, start = tomorrow.plusDays(5).atTime(9, 0).atZone(zone).toInstant()),
            outing.copy(id = 7, start = clock.instant().minusSeconds(3600)),
        )

        assertTrue(monitor.refresh().isEmpty())
        coVerify(exactly = 0) { predictionRepository.getCachedPredictions(any()) }
    }

    @Test
    fun `the red zone of the dam above a canyon is told once on the day of the outing, before it starts`() = runTest {
        // The outing is tomorrow: nothing yet, the EDF status is not read.
        assertTrue(monitor.refreshDamAlerts().isEmpty())
        coVerify(exactly = 0) { edfRepository.getStatus(any()) }

        outings.value = listOf(outing.copy(start = clock.instant().plusSeconds(2 * 3600)))
        val alert = monitor.refreshDamAlerts().single()
        assertEquals("Riolan", alert.canyonName)
        assertEquals("Lac d'Ossoue", alert.reservoirName)
        monitor.markDamAlerted(alert)
        assertTrue(monitor.refreshDamAlerts().isEmpty())

        // Back in the green zone, then red again: told again.
        edfState = EdfPracticabilityCondition.APPROPRIATE
        assertTrue(monitor.refreshDamAlerts().isEmpty())
        edfState = EdfPracticabilityCondition.NOT_APPROPRIATE
        assertEquals(1, monitor.refreshDamAlerts().size)
    }

    @Test
    fun `canyons without an EDF dam are not read`() = runTest {
        every { edfRepository.getReference(42) } returns null
        outings.value = listOf(outing.copy(start = clock.instant().plusSeconds(2 * 3600)))

        assertTrue(monitor.refreshDamAlerts().isEmpty())
        coVerify(exactly = 0) { edfRepository.getStatus(any()) }
    }

    @Test
    fun `a storm appearing on the day of an outing is told once, and again only if it had gone`() = runTest {
        val alert = monitor.refreshWeatherAlerts().single()
        assertEquals("Riolan", alert.canyonName)
        assertEquals(1, alert.horizonDays)
        assertEquals(tomorrow, alert.risk.storm?.date)
        monitor.markWeatherAlerted(alert)
        assertTrue(monitor.refreshWeatherAlerts().isEmpty())

        // A forecast that could not be read says nothing: the storm already told is not told again.
        isWeatherReadable = false
        assertTrue(monitor.refreshWeatherAlerts().isEmpty())
        isWeatherReadable = true
        assertTrue(monitor.refreshWeatherAlerts().isEmpty())

        weatherCode = 3
        assertTrue(monitor.refreshWeatherAlerts().isEmpty())
        weatherCode = 95
        assertEquals(1, monitor.refreshWeatherAlerts().size)
    }

    @Test
    fun `a forecast read lately is not read again, and one more than two days ahead is left out`() = runTest {
        coEvery { weatherRepository.getCachedCanyonWeather(42) } answers { weather() }
        assertEquals(1, monitor.refreshWeatherAlerts().size)
        coVerify(exactly = 0) { weatherRepository.getCanyonWeather(any()) }

        outings.value =
            listOf(outing.copy(start = outing.start.plusSeconds(3 * 86_400), expectedBack = outing.expectedBack.plusSeconds(3 * 86_400)))
        assertTrue(monitor.refreshWeatherAlerts().isEmpty())
    }

    @Test
    fun `yellow during an outing is told once without a sound, then only when it gets worse`() = runTest {
        val alert = toldNow().single()
        assertTrue(alert.isSilent)
        assertEquals(1, alert.horizonDays)
        assertEquals(storm, alert.warning)
        assertTrue(toldNow().isEmpty())

        // Gone, then back at the same colour: nothing new to say.
        warnings = emptyList()
        assertTrue(toldNow().isEmpty())
        warnings = listOf(storm)
        assertTrue(toldNow().isEmpty())

        warnings = listOf(storm, storm.copy(level = VigilanceLevel.ORANGE))
        assertFalse(toldNow().single().isSilent)
        assertTrue(toldNow().isEmpty())
    }

    @Test
    fun `a warning outside the hours of the outing is not told`() = runTest {
        // The outing ends at 15:00.
        warnings = listOf(storm.copy(from = outing.latestBack, until = outing.latestBack.plusSeconds(3600)))
        assertTrue(toldNow().isEmpty())
        warnings = listOf(storm.copy(from = outing.start.minusSeconds(7200), until = outing.start))
        assertTrue(toldNow().isEmpty())
    }

    @Test
    fun `at night or when the notification could not be shown, the vigilance is told at the next check`() = runTest {
        assertTrue(toldNow(canTell = false).isEmpty())
        assertEquals(1, toldNow(isShown = false).size)
        assertEquals(1, toldNow().size)
        assertTrue(toldNow().isEmpty())
    }

    @Test
    fun `yellow is left out when the forecast already told of the storm, orange is not`() = runTest {
        monitor.markWeatherAlerted(monitor.refreshWeatherAlerts().single())
        assertTrue(toldNow().isEmpty())

        warnings = listOf(storm.copy(level = VigilanceLevel.ORANGE))
        assertEquals(1, toldNow().size)
    }

    @Test
    fun `without network the bulletin kept still warns, and nothing is asked`() = runTest {
        every { online.isCurrentlyOnline() } returns false
        assertEquals(1, toldNow().size)
        coVerify(exactly = 0) { vigilanceRepository.refreshIfOlderThan(any()) }
    }

    @Test
    fun `an outing moved to another day is told again, and one abroad has no vigilance`() = runTest {
        assertEquals(1, toldNow().size)
        outings.value =
            listOf(outing.copy(start = outing.start.minusSeconds(80_000), expectedBack = outing.expectedBack.minusSeconds(80_000)))
        warnings = listOf(storm.copy(from = Instant.parse("2026-07-14T16:00:00Z")))
        assertEquals(0, toldNow().single().horizonDays)

        coEvery { vigilanceRepository.get(any()) } returns null
        outings.value = listOf(outing.copy(id = 8))
        assertTrue(toldNow().isEmpty())
    }

    private fun weather() = CanyonWeather(
        target = WeatherTarget(43.9, 6.9, WeatherLocationSource.UPSTREAM_PARKING),
        timezone = "Europe/Paris",
        fetchedAt = clock.instant(),
        daily = listOf(DailyWeather(tomorrow, weatherCode = weatherCode)),
    )

    private fun predictions(level: PredictedDebitLevel) = CanyonDebitPredictions(
        timezone = "Europe/Paris",
        computedAt = clock.instant(),
        predictions = (0..2).map { horizon ->
            DailyDebitPrediction(
                date = LocalDate.of(2026, 7, 14).plusDays(horizon.toLong()),
                horizonDays = horizon,
                level = level,
                probabilities = mapOf(PredictedDebitLevel.HIGH to 0.45),
                highThreshold = 0.3,
                ordinalLevel = NiveauDebit.GROS,
            )
        },
    )

    private fun detail() = CanyonDetail(
        canyon = Canyon(
            id = 42,
            nom = "Riolan",
            nomComplet = "Canyon du Riolan",
            pays = "France",
            commune = "Sigale",
            cotation = "v4a4III",
            url = "/c/42",
        ),
        geoPoints = listOf(GeoPoint(id = 1, canyonId = 42, type = GeoPointType.PARKING_AMONT, latitude = 43.9, longitude = 6.9)),
    )
}

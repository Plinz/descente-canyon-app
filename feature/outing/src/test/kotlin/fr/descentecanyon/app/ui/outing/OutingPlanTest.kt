package fr.descentecanyon.app.ui.outing

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.AppException
import fr.descentecanyon.app.domain.model.AppLink
import fr.descentecanyon.app.domain.model.AppLinks
import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonChain
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonLink
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DailyWeather
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.DriveTimeSource
import fr.descentecanyon.app.domain.model.GearGroup
import fr.descentecanyon.app.domain.model.GearItem
import fr.descentecanyon.app.domain.model.GearKey
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.LogbookSource
import fr.descentecanyon.app.domain.model.MessageAudience
import fr.descentecanyon.app.domain.model.MessageSection
import fr.descentecanyon.app.domain.model.MonthPeriod
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingLink
import fr.descentecanyon.app.domain.model.OutingPhase
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.PublishedShare
import fr.descentecanyon.app.domain.model.ReceivedShare
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.ShareCodec
import fr.descentecanyon.app.domain.model.SharedContent
import fr.descentecanyon.app.domain.model.SharedOuting
import fr.descentecanyon.app.domain.model.SharedOutingSummary
import fr.descentecanyon.app.domain.model.SharedTiming
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.model.WeatherLocationSource
import fr.descentecanyon.app.domain.model.WeatherTarget
import fr.descentecanyon.app.domain.model.normalizeForSearch
import fr.descentecanyon.app.domain.repository.CanyonNotesRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.repository.SeasonalityRepository
import fr.descentecanyon.app.domain.repository.ShareRepository
import fr.descentecanyon.app.domain.repository.WeatherRepository
import fr.descentecanyon.app.domain.usecase.EndOutingUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonDebitPredictionsUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonPreviewUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonWeatherUseCase
import fr.descentecanyon.app.domain.usecase.GetDriveTimeUseCase
import fr.descentecanyon.app.domain.usecase.GetPersonalPaceUseCase
import fr.descentecanyon.app.testutil.FakeDriveTimeRepository
import fr.descentecanyon.app.testutil.FakeOutingPreferencesRepository
import fr.descentecanyon.app.testutil.FakeOutingRepository
import fr.descentecanyon.app.testutil.FakePlaceRepository
import fr.descentecanyon.app.testutil.FakeStayRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OutingPlanTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("Europe/Paris")
    private val clock = Clock.fixed(LocalDateTime.of(2026, 7, 14, 8, 5).atZone(zone).toInstant(), zone)
    private val outingRepository = FakeOutingRepository()
    private val placeRepository = FakePlaceRepository()
    private val stayRepository = FakeStayRepository(outings = outingRepository)
    private val driveTimeRepository = FakeDriveTimeRepository(route = DriveTime(40, DriveTimeSource.ROUTE, 31.0))
    private val preferences = FakeOutingPreferencesRepository()
    private val logged = mutableListOf<LogbookEntry>()
    private val logbookRepository = mockk<LogbookRepository> {
        coEvery { record(any()) } answers {
            logged += firstArg<LogbookEntry>()
            true
        }
        every { observeAll() } returns flowOf(emptyList())
    }
    private val memo = MutableStateFlow<String?>(null)
    private val canyonNotesRepository = mockk<CanyonNotesRepository> { every { observeNote(42) } returns memo }

    private fun at(hour: Int, minute: Int): LocalDateTime = LocalDateTime.of(2026, 7, 14, hour, minute)

    @Test
    fun `the plan stretches the sheet with the time at the parking and an offline sunset, kept once confirmed`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        val schedule = state.schedule!!
        // Arrival at 8:15, 20 min to gear up, then 30 min / 2 h / 1 h on the sheet.
        assertEquals(at(8, 35), schedule.walkStart)
        assertEquals(at(12, 5), state.expectedBack)
        assertEquals(at(12, 58), state.latestBack)
        assertEquals(at(14, 58), state.alertAt)
        assertTrue(state.daylight is DaylightCheck.Ok)
        assertEquals(listOf("112", "15", "18", "17"), state.emergencyNumbers.map { it.number })
        // Only looked at: nothing is kept.
        assertEquals(OutingStage.NEW, state.stage)
        assertEquals(emptyList<Any>(), outingRepository.outings.value)

        // Changes are only shown until the outing is confirmed: there is no draft.
        viewModel.selectAlertMargin(3)
        viewModel.selectGroupSize(6)
        advanceUntilIdle()
        assertEquals(emptyList<Any>(), outingRepository.outings.value)
        assertEquals(OutingStage.NEW, viewModel.uiState.value.stage)

        viewModel.confirm()
        advanceUntilIdle()
        val outing = outingRepository.outings.value.single()
        assertEquals(6, outing.groupSize)
        assertEquals(Duration.ofHours(3), Duration.between(outing.latestBack, outing.alertAt))
        assertEquals(outing, viewModel.uiState.value.savedOuting)
        // Leaving within two hours: the outing is under way.
        assertEquals(OutingStage.UNDERWAY, viewModel.uiState.value.stage)

        viewModel.markBack()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.savedOuting)
        assertEquals(OutingStage.NEW, viewModel.uiState.value.stage)
        assertEquals(emptyList<Any>(), outingRepository.outings.value)
        assertEquals(LogbookSource.OUTING, logged.single().source)
    }

    @Test
    fun `from a starting place the time set is the departure, and the drive is estimated then routed`() = runTest {
        placeRepository.places.value = listOf(Place("Camping", 44.0, 6.8, lastUsedAt = 5, id = 7))
        val viewModel = viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(7L, state.choices.placeId)
        assertEquals(OutingAnchor.LEAVE_PLACE, state.choices.anchor)
        assertEquals(DriveTime(40, DriveTimeSource.ROUTE, 31.0), state.drive)
        assertEquals(at(8, 15), state.schedule?.leavePlace)
        assertEquals(at(8, 55), state.schedule?.arriveParking)

        // The user knows the road better: their time stays for this place and canyon.
        viewModel.setManualDrive(25)
        viewModel.selectAnchorTime(LocalTime.of(8, 30))
        advanceUntilIdle()
        assertEquals(DriveTime(25, DriveTimeSource.MANUAL), viewModel.uiState.value.drive)
        assertEquals(at(8, 55), viewModel.uiState.value.schedule?.arriveParking)

        viewModel.confirm()
        advanceUntilIdle()
        assertEquals(at(8, 30).atZone(zone).toInstant(), outingRepository.outings.value.single().departure)
        assertEquals(6L, placeRepository.places.value.single().lastUsedAt)

        // Without a place, the time set is the arrival at the parking.
        viewModel.selectPlace(null)
        advanceUntilIdle()
        assertEquals(OutingAnchor.ARRIVE_PARKING, viewModel.uiState.value.choices.anchor)
        assertNull(viewModel.uiState.value.schedule?.leavePlace)
        assertNull(outingRepository.outings.value.single().departure)
    }

    @Test
    fun `a planned outing reopened from a place keeps its drive, even when the drive comes during a write`() = runTest {
        placeRepository.places.value = listOf(Place("Camping", 44.0, 6.8, lastUsedAt = 5, id = 7))
        val first = viewModel()
        advanceUntilIdle()
        first.setManualDrive(25)
        first.confirm()
        advanceUntilIdle()
        val kept = outingRepository.outings.value.single()
        assertEquals(at(8, 15).atZone(zone).toInstant(), kept.departure)

        // Reopened, the plan is first computed before the drive is read again: those times are not kept,
        // even when the drive comes while a write is under way.
        driveTimeRepository.storedDelayMillis = 100
        outingRepository.saveDelayMillis = 1_000
        val reopened = viewModel(outingId = kept.id)
        advanceUntilIdle()

        assertEquals(kept, outingRepository.outings.value.single())
        assertEquals(kept.expectedBack, reopened.uiState.value.expectedBack?.atZone(zone)?.toInstant())
    }

    @Test
    fun `once confirmed every change is kept at once, and a planned outing reopens as it was`() = runTest {
        val first = viewModel()
        advanceUntilIdle()
        first.selectGroupLevel(GroupLevel.WITH_BEGINNERS)
        first.confirm()
        // Changes right after the confirmation are kept with it.
        first.adjustPhase(0, OutingPhase.DESCENT, 30)
        advanceUntilIdle()
        val id = outingRepository.outings.value.single().id
        assertEquals(mapOf(OutingPhase.DESCENT to 30), outingRepository.outings.value.single().choices?.adjustments)

        val reopened = viewModel(outingId = id)
        advanceUntilIdle()
        assertEquals(first.uiState.value.choices, reopened.uiState.value.choices)
        assertEquals(id, reopened.uiState.value.savedOuting?.id)

        reopened.toggleGear("gear:HELMET")
        reopened.selectGroupSize(8)
        advanceUntilIdle()
        val updated = outingRepository.outings.value.single()
        assertEquals(id, updated.id)
        assertEquals(8, updated.groupSize)
        assertEquals(setOf("gear:HELMET"), updated.choices?.checkedGear)

        assertEquals(false, reopened.uiState.value.deleted)
        reopened.deleteOuting()
        advanceUntilIdle()
        assertEquals(emptyList<Any>(), outingRepository.outings.value)
        assertEquals(OutingStage.NEW, reopened.uiState.value.stage)
        // Out of the database first, then the screen closes.
        assertEquals(true, reopened.uiState.value.deleted)
    }

    @Test
    fun `a day out of the usual season of the canyon is told`() = runTest {
        // Reported from June to September only; the plan is for the 14th of July, then for November.
        val summer = (6..9).flatMap { month ->
            List(10) { Debit(canyonId = 42, date = LocalDate.of(2025, month, 1 + it), niveau = NiveauDebit.CORRECT) }
        }
        val viewModel = viewModel(reports = summer)
        advanceUntilIdle()
        assertEquals(SeasonCheck.InSeason, viewModel.uiState.value.season)

        viewModel.selectDate(LocalDate.of(2026, 11, 7))
        advanceUntilIdle()
        assertEquals(
            SeasonCheck.OffSeason(Month.NOVEMBER, 0, 40, listOf(MonthPeriod(Month.JUNE, Month.SEPTEMBER))),
            viewModel.uiState.value.season,
        )
    }

    @Test
    fun `a canyon in another time zone is planned in its own hours`() = runTest {
        // The phone is in Paris (8:05), the canyon in La Réunion, two hours ahead in July (10:05).
        val viewModel = viewModel(parking = -21.1 to 55.5)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        val reunion = ZoneId.of("Indian/Reunion")
        assertEquals(reunion, state.zone)
        // Today at the next quarter hour of La Réunion, 20 min to gear up.
        assertEquals(LocalDateTime.of(2026, 7, 14, 10, 35), state.schedule!!.walkStart)
        // The sunset of La Réunion in its own hours (about 17:50), not two hours earlier.
        assertTrue(state.sunset!! > LocalTime.of(17, 20) && state.sunset!! < LocalTime.of(18, 20))

        viewModel.confirm()
        advanceUntilIdle()
        assertEquals(LocalDateTime.of(2026, 7, 14, 10, 35).atZone(reunion).toInstant(), outingRepository.outings.value.single().start)
    }

    @Test
    fun `sending the plan to a relative plans the outing, and the relative is told again when the alert moves`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.markRelativeInformed()
        advanceUntilIdle()
        val saved = outingRepository.outings.value.single()
        assertEquals(saved.alertAt, saved.informedAlertAt)

        // Pushed back during the outing: the relative keeps the old time until the message is said gone.
        viewModel.delayAlert(60)
        advanceUntilIdle()
        val pushed = outingRepository.outings.value.single()
        assertEquals(saved.alertAt.plus(Duration.ofHours(1)), pushed.alertAt)
        assertEquals(saved.alertAt, pushed.informedAlertAt)
        assertTrue(viewModel.uiState.value.alertChangedSinceInformed)

        // The message left: the relative has the new time.
        viewModel.markRelativeInformed()
        advanceUntilIdle()
        val delayed = outingRepository.outings.value.single()
        assertEquals(delayed.alertAt, delayed.informedAlertAt)
        assertFalse(viewModel.uiState.value.alertChangedSinceInformed)

        // A new arrival time moves the alert: the relative has to be told again.
        viewModel.selectAnchorTime(LocalTime.of(9, 0))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.alertChangedSinceInformed)
        assertEquals(delayed.informedAlertAt, outingRepository.outings.value.single().informedAlertAt)
    }

    @Test
    fun `a canyon chosen for a day of a stay is planned at once for the stay, with the routed drive`() = runTest {
        placeRepository.places.value = listOf(Place("Camping", 44.0, 6.8, id = 7))
        stayRepository.stays.value = listOf(Stay(7, LocalDate.of(2026, 7, 14), LocalDate.of(2026, 7, 16), id = 3))
        val viewModel = viewModel(date = LocalDate.of(2026, 7, 15), stayId = 3)
        advanceUntilIdle()

        val outing = outingRepository.outings.value.single()
        assertEquals(3L, outing.stayId)
        assertEquals(LocalDate.of(2026, 7, 15), outing.choices?.date)
        assertEquals(7L, outing.choices?.placeId)
        // Leaving the campsite at nine, 40 min of road (the route found after the estimate) and 20 min to gear up.
        assertEquals(LocalDateTime.of(2026, 7, 15, 10, 0).atZone(zone).toInstant(), outing.start)
        assertEquals(OutingStage.PLANNED, viewModel.uiState.value.stage)
        assertTrue(viewModel.uiState.value.addedToStay)

        // Moved out of the stay, it no longer belongs to it.
        viewModel.selectDate(LocalDate.of(2026, 7, 20))
        advanceUntilIdle()
        assertNull(outingRepository.outings.value.single().stayId)
    }

    @Test
    fun `a new day of a stay takes the group of its nearest outing`() = runTest {
        placeRepository.places.value = listOf(Place("Camping", 44.0, 6.8, id = 7))
        stayRepository.stays.value = listOf(Stay(7, LocalDate.of(2026, 7, 14), LocalDate.of(2026, 7, 20), id = 3))
        val start = LocalDateTime.of(2026, 7, 15, 9, 0).atZone(zone).toInstant()
        val group = OutingChoices(LocalDate.of(2026, 7, 15), LocalTime.of(9, 0), groupSize = 7, groupLevel = GroupLevel.WITH_BEGINNERS)
        outingRepository.save(
            PlannedOuting(43, "Riolan aval", start, start, start, choices = group.withPlace(7).copy(meetAtPlace = true), stayId = 3),
        )

        val viewModel = viewModel(date = LocalDate.of(2026, 7, 17), stayId = 3)
        advanceUntilIdle()

        val choices = viewModel.uiState.value.choices
        assertEquals(7, choices.groupSize)
        assertEquals(GroupLevel.WITH_BEGINNERS, choices.groupLevel)
        assertTrue(choices.meetAtPlace)
    }

    @Test
    fun `another canyon for a day of a stay keeps the outing, its day and its group`() = runTest {
        placeRepository.places.value = listOf(Place("Camping", 44.0, 6.8, id = 7))
        stayRepository.stays.value = listOf(Stay(7, LocalDate.of(2026, 7, 14), LocalDate.of(2026, 7, 20), id = 3))
        val start = LocalDateTime.of(2026, 7, 16, 10, 0).atZone(zone).toInstant()
        val choices = OutingChoices(
            LocalDate.of(2026, 7, 16),
            LocalTime.of(8, 30),
            groupSize = 6,
            adjustments = mapOf(OutingPhase.DESCENT to 30),
            note = "Covoiturage",
            nextCanyons = listOf(NextCanyon(44, "Loin")),
        ).withPlace(7)
        val id = outingRepository.save(PlannedOuting(43, "Riolan aval", start, start, start, choices = choices, stayId = 3))

        // The Riolan picked for that day in place of the lower part.
        val viewModel = viewModel(outingId = id)
        advanceUntilIdle()

        val changed = outingRepository.outings.value.single()
        assertEquals(id, changed.id)
        assertEquals("Riolan", changed.title)
        assertEquals(3L, changed.stayId)
        assertEquals(LocalDate.of(2026, 7, 16), changed.choices?.date)
        assertEquals(LocalTime.of(8, 30), changed.choices?.anchorTime)
        assertEquals(6, changed.groupSize)
        assertEquals("Covoiturage", changed.choices?.note)
        // What belonged to the lower part goes.
        assertEquals(emptyMap<OutingPhase, Int>(), changed.choices?.adjustments)
        assertEquals(emptyList<NextCanyon>(), changed.choices?.nextCanyons)
        assertEquals(OutingStage.PLANNED, viewModel.uiState.value.stage)
    }

    @Test
    fun `the starting place follows the day while it is the default one`() = runTest {
        placeRepository.places.value = listOf(Place("Maison", 45.2, 5.7, lastUsedAt = 10, id = 1), Place("Camping", 44.0, 6.8, id = 7))
        stayRepository.stays.value = listOf(Stay(7, LocalDate.of(2026, 7, 16), LocalDate.of(2026, 7, 18), id = 3))
        val viewModel = viewModel()
        advanceUntilIdle()
        assertEquals(1L, viewModel.uiState.value.choices.placeId)

        // A day of the stay: from the campsite, and the stay counts it once planned.
        viewModel.selectDate(LocalDate.of(2026, 7, 17))
        viewModel.confirm()
        advanceUntilIdle()
        assertEquals(7L, viewModel.uiState.value.choices.placeId)
        val outing = outingRepository.outings.value.single()
        assertTrue(stayRepository.stays.value.single().includes(outing))

        // After the stay, from home again.
        viewModel.selectDate(LocalDate.of(2026, 7, 20))
        advanceUntilIdle()
        assertEquals(1L, viewModel.uiState.value.choices.placeId)

        // A place picked by the user stays whatever the day.
        viewModel.selectPlace(null)
        viewModel.selectDate(LocalDate.of(2026, 7, 17))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.choices.placeId)
    }

    @Test
    fun `a day ahead that would end at night starts earlier, at a quarter hour`() = runTest {
        // Nine people discovering canyoning, in December: from nine, back after the sunset.
        preferences.settings.value = OutingSettings(defaultGroupSize = 9, defaultGroupLevel = GroupLevel.DISCOVERY)
        val late = viewModel(date = LocalDate.of(2026, 12, 15))
        advanceUntilIdle()

        val state = late.uiState.value
        val start = state.choices.anchorTime
        assertTrue("$start", start.isBefore(LocalTime.of(9, 0)) && !start.isBefore(LocalTime.of(6, 0)))
        assertEquals(0, start.minute % 15)
        assertFalse(state.daylight is DaylightCheck.Late)
        // Only a default: nothing is kept before the outing is confirmed.
        assertTrue(outingRepository.outings.value.isEmpty())
    }

    @Test
    fun `a day ahead within daylight keeps nine o'clock`() = runTest {
        val viewModel = viewModel(date = LocalDate.of(2026, 7, 20))
        advanceUntilIdle()
        assertEquals(LocalTime.of(9, 0), viewModel.uiState.value.choices.anchorTime)
    }

    @Test
    fun `a canyon chained on foot follows the end of the first one, with the shuttle of the day and one alert`() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.canyonPicker.collect {} }
        advanceUntilIdle()
        viewModel.confirm()
        advanceUntilIdle()

        // Around the canyon: the next part of the stream, not the canyon 50 km away.
        viewModel.searchCanyons("")
        advanceUntilIdle()
        val candidate = viewModel.canyonPicker.value.candidates.single()
        assertEquals(43, candidate.id)
        viewModel.searchCanyons("loin")
        advanceUntilIdle()
        assertEquals(listOf(44), viewModel.canyonPicker.value.candidates.map { it.id })

        viewModel.addCanyon(candidate)
        advanceUntilIdle()
        // The flow of the day is the one of each canyon.
        assertEquals(NiveauDebit.GROS, viewModel.uiState.value.nextCanyons.single().estimate?.ordinalLevel)
        val state = viewModel.uiState.value
        assertEquals("Riolan + Riolan aval", state.title)
        assertEquals(CanyonLink.ON_FOOT, state.nextCanyons.single().canyon.link)
        // The shuttle of the lower part: the cars meet at its end, 20 min of shuttle, 20 min to gear up.
        assertEquals(4.0, state.sheetShuttle?.distanceKm)
        assertEquals(at(8, 55), state.schedule?.walkStart)
        // 30 min + 2 h in the Riolan, 1 h out of it, 10 min to the lower part, 1 h in it and 20 min back.
        assertEquals(at(12, 35), state.schedule?.nextCanyons?.single()?.descentStart?.estimate)
        assertEquals(at(13, 55), state.expectedBack)
        val planned = outingRepository.outings.value.single()
        assertEquals(listOf(42, 43), planned.canyonIds)
        assertEquals(at(11, 25).atZone(zone).toInstant(), planned.choices?.nextCanyons?.single()?.from)

        // By car: packing up, the drive between the parkings and gearing up again.
        viewModel.selectLink(0, CanyonLink.BY_CAR)
        advanceUntilIdle()
        val drive = viewModel.uiState.value.nextCanyons.single().drive!!
        val byCar = viewModel.uiState.value.schedule?.nextCanyons?.single()
        assertEquals(at(12, 25).plusMinutes(40L + drive.minutes + 10), byCar?.descentStart?.estimate)

        // Straight on: the lower part starts at the end of the Riolan, neither its return nor the approach counted.
        viewModel.selectLink(0, CanyonLink.CONTINUOUS)
        advanceUntilIdle()
        assertEquals(at(11, 25), viewModel.uiState.value.schedule?.nextCanyons?.single()?.descentStart?.estimate)
        assertEquals(at(12, 45), viewModel.uiState.value.expectedBack)
        assertEquals(CanyonLink.CONTINUOUS, outingRepository.outings.value.single().choices?.nextCanyons?.single()?.link)
        assertNull(viewModel.uiState.value.nextCanyons.single().chain)

        viewModel.adjustPhase(1, OutingPhase.DESCENT, 15)
        advanceUntilIdle()
        assertEquals(mapOf(OutingPhase.DESCENT to 15), outingRepository.outings.value.single().choices?.nextCanyons?.single()?.adjustments)

        // Back from both: each canyon goes to the logbook.
        viewModel.markBack()
        advanceUntilIdle()
        assertEquals(listOf(42, 43), logged.map { it.canyonId })

        viewModel.removeCanyon(0)
        advanceUntilIdle()
        assertEquals("Riolan", viewModel.uiState.value.title)
        assertEquals(at(12, 5), viewModel.uiState.value.expectedBack)
    }

    @Test
    fun `the canyons the topos say follow come first, and their way between is counted`() = runTest {
        // The topos say the far canyon follows the Riolan straight on, the next part 25 min on foot.
        val chains = listOf(
            CanyonChain(42, 44, CanyonChain.Way.STRAIGHT_ON),
            CanyonChain(42, 43, CanyonChain.Way.ON_FOOT, minutes = 25),
        )
        val viewModel = viewModel(chains = chains)
        backgroundScope.launch { viewModel.canyonPicker.collect {} }
        advanceUntilIdle()

        viewModel.searchCanyons("")
        advanceUntilIdle()
        // Both follow the Riolan, nearest first: the far one is listed too, though 50 km away.
        assertEquals(listOf(43, 44), viewModel.canyonPicker.value.candidates.map { it.id })
        val onFoot = viewModel.canyonPicker.value.candidates.first()
        assertEquals(CanyonChain.Way.ON_FOOT, onFoot.chain?.way)

        viewModel.addCanyon(onFoot)
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(CanyonLink.ON_FOOT, state.nextCanyons.single().canyon.link)
        assertEquals(25, state.nextCanyons.single().chain?.minutes)
        // 25 min from the end of the Riolan (11:25): neither its 1 h return nor the 10 min approach.
        assertEquals(at(11, 50), state.schedule?.nextCanyons?.single()?.descentStart?.estimate)

        // By car, the drive counts again.
        viewModel.selectLink(0, CanyonLink.BY_CAR)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.value.schedule?.nextCanyons?.single()?.direct)

        // The far one, straight on.
        viewModel.removeCanyon(0)
        viewModel.searchCanyons("")
        advanceUntilIdle()
        viewModel.addCanyon(viewModel.canyonPicker.value.candidates.first { it.id == 44 })
        advanceUntilIdle()
        assertEquals(CanyonLink.CONTINUOUS, viewModel.uiState.value.nextCanyons.single().canyon.link)
    }

    @Test
    fun `leaving now sets today at the time of now, and the outing confirmed is under way`() = runTest {
        val viewModel = viewModel(date = LocalDate.of(2026, 7, 20))
        advanceUntilIdle()

        viewModel.departNow()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 7, 14), viewModel.uiState.value.choices.date)
        assertEquals(LocalTime.of(8, 5), viewModel.uiState.value.choices.anchorTime)
        // Like any change, only shown until the outing is confirmed.
        assertTrue(outingRepository.outings.value.isEmpty())

        viewModel.confirm()
        advanceUntilIdle()
        assertEquals(LocalTime.of(8, 5), outingRepository.outings.value.single().choices?.anchorTime)
        assertEquals(OutingStage.UNDERWAY, viewModel.uiState.value.stage)
    }

    @Test
    fun `the gear list follows the user's changes and the outing`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.gear.any { it.id == "hint:ROPE" })

        viewModel.hideGear(GearKey.KNIFE)
        viewModel.addCustomGear(GearGroup.SHARED, "  Kit spit ")
        advanceUntilIdle()
        val gear = viewModel.uiState.value.gear
        assertFalse(gear.any { it.id == "gear:KNIFE" })
        assertEquals("Kit spit", (gear.last { it.group == GearGroup.SHARED } as GearItem.Custom).label)
        assertEquals(setOf(GearKey.KNIFE), preferences.gear.value.hidden)
    }

    @Test
    fun `the memo of the canyon is read again while preparing`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()
        assertEquals(null, viewModel.uiState.value.memo)

        memo.value = "Parking après le pont, 2x40 m"
        advanceUntilIdle()
        assertEquals("Parking après le pont, 2x40 m", viewModel.uiState.value.memo)
    }

    @Test
    fun `each message carries the sections of its audience`() {
        val data = OutingMessageData(
            canyonName = "Riolan", cotation = "v4a4III", place = "Sigale", day = "Mardi", startingPlace = "Camping", leavePlace = "08:00",
            backAtPlace = "16:00", meetingTime = "08:35",
            meetingParking = GeoPoint(
                canyonId = 42,
                type = GeoPointType.PARKING_AVAL,
                latitude = 43.8,
                longitude = 6.9,
            ),
            walkStart = "09:30", descentStart = "10:00", back = "14:40", backEarliest = "14:10", backLatest = "16:00",
            approachDuration = "30 min", inCanyonDuration = "4 h 30", groupSize = 6, alertTime = "18:00", emergencyNumber = "112",
            downstreamParking = GeoPoint(canyonId = 42, type = GeoPointType.PARKING_AVAL, latitude = 43.8, longitude = 6.9), shuttleKm = 5,
            sheetApproach = "30 min", sheetDescent = "3 h", sheetBack = "10 min", cascadeMax = 25, rope = 60, forecast = "Ensoleillé",
            sharedGear = listOf(
                "Corde 60 m",
                "Kit",
            ),
            guestsBring = listOf("Maillot"), guestsProvided = listOf("Casque"), note = "Covoiturage",
            sheetUrl = "https://example.test/42",
        )
        val coordinates = "43.80000, 6.90000 (https://www.openstreetmap.org/?mlat=43.80000&mlon=6.90000#map=15/43.80000/6.90000)"

        assertEquals(
            listOf(
                "H Riolan v4a4III",
                "P Sigale",
                "DAY Mardi [LEAVE Camping 08:00, WALK 09:30, BACK 14:40, BACKPLACE Camping 16:00]",
                "GROUP 6",
                "SAFE 18:00 112",
                "DOWN $coordinates",
                "SHUTTLE 5",
                "Covoiturage",
                "SHEET https://example.test/42",
            ),
            buildOutingMessage(TestStrings, data, MessageAudience.RELATIVE, MessageAudience.RELATIVE.defaultSections).lines(),
        )
        assertEquals(
            listOf(
                "HT Riolan v4a4III Mardi",
                "MEET 08:35 $coordinates",
                "PROG [WALK 09:30, DESCENT 10:00, RANGE 14:40 14:10 16:00]",
                "DOWN $coordinates",
                "SHUTTLE 5",
                "CANYON 30 min 3 h 10 min",
                "FIG 25 60",
                "WEATHER Ensoleillé",
                "SHARED Corde 60 m, Kit",
                "Covoiturage",
                "SHEET https://example.test/42",
            ),
            buildOutingMessage(TestStrings, data, MessageAudience.TEAM, MessageAudience.TEAM.defaultSections).lines(),
        )
        assertEquals(
            listOf(
                "HG Riolan Mardi",
                "PLACE 08:00 Camping",
                "PROG [APPROACH 30 min, CANYON 4 h 30, BACK 14:40]",
                "WEATHER Ensoleillé",
                "CONFIRM",
                "BRING Maillot",
                "PROVIDED Casque",
                "Covoiturage",
            ),
            buildOutingMessage(
                TestStrings,
                data.copy(meetAtPlace = true),
                MessageAudience.GUESTS,
                MessageAudience.GUESTS.defaultSections,
            ).lines(),
        )
        assertEquals(
            listOf("H Riolan v4a4III", "P Sigale", "SAFE 18:00 112", "Covoiturage"),
            buildOutingMessage(TestStrings, data, MessageAudience.RELATIVE, setOf(MessageSection.SAFETY)).lines(),
        )
        // The outing's link, once made, comes before the sheet; without it, no line.
        val withLink = data.copy(outingLink = "https://dc-app.fr/s/k3F9x2pQa")
        val team = buildOutingMessage(TestStrings, withLink, MessageAudience.TEAM, MessageAudience.TEAM.defaultSections).lines()
        assertEquals(
            listOf("Covoiturage", "LINK https://dc-app.fr/s/k3F9x2pQa", "SHEET https://example.test/42"),
            team.takeLast(3),
        )
        assertEquals(
            "LINK https://dc-app.fr/s/k3F9x2pQa",
            buildOutingMessage(TestStrings, withLink, MessageAudience.GUESTS, MessageAudience.GUESTS.defaultSections).lines().last(),
        )
        assertEquals(
            false,
            buildOutingMessage(TestStrings, withLink, MessageAudience.RELATIVE, MessageAudience.RELATIVE.defaultSections).contains("LINK"),
        )
        // A canyon without sheet on the site and without the app's domain: no empty "sheet" line.
        assertEquals(
            false,
            buildOutingMessage(
                TestStrings,
                data.copy(sheetUrl = ""),
                MessageAudience.TEAM,
                MessageAudience.TEAM.defaultSections,
            ).contains("SHEET"),
        )
    }

    private object TestStrings : OutingMessageStrings {
        override fun headerRelative(name: String, cotation: String) = "H $name $cotation"
        override fun headerTeam(name: String, cotation: String, day: String) = "HT $name $cotation $day"
        override fun headerGuests(name: String, day: String) = "HG $name $day"
        override fun place(place: String) = "P $place"
        override fun meetingAtParking(time: String, coordinates: String) = "MEET $time $coordinates"
        override fun meetingAtParkingUnknown(time: String) = "MEET $time"
        override fun meetingAtPlace(time: String, place: String) = "PLACE $time $place"
        override fun scheduleDay(day: String, steps: String) = "DAY $day [$steps]"
        override fun schedule(steps: String) = "PROG [$steps]"
        override fun stepLeavePlace(place: String, time: String) = "LEAVE $place $time"
        override fun stepWalk(time: String) = "WALK $time"
        override fun stepDescent(time: String) = "DESCENT $time"
        override fun stepBack(time: String) = "BACK $time"
        override fun stepBackRange(time: String, earliest: String, latest: String) = "RANGE $time $earliest $latest"
        override fun stepBackAtPlace(place: String, time: String) = "BACKPLACE $place $time"
        override fun stepApproach(duration: String) = "APPROACH $duration"
        override fun stepInCanyon(duration: String) = "CANYON $duration"
        override fun group(size: Int) = "GROUP $size"
        override fun safetyRelative(alertTime: String, number: String) = "SAFE $alertTime $number"
        override fun safetyOthers(alertTime: String, number: String) = "SAFE-O $alertTime $number"
        override fun downstreamParking(coordinates: String) = "DOWN $coordinates"
        override fun upstreamParking(coordinates: String) = "UP $coordinates"
        override fun shuttle(km: Int) = "SHUTTLE $km"
        override fun canyon(approach: String, descent: String, back: String) = "CANYON $approach $descent $back"
        override fun canyonFigures(cascadeMax: Int?, rope: Int?) = "FIG $cascadeMax $rope"
        override fun weather(forecast: String) = "WEATHER $forecast"
        override fun storm() = "STORM"
        override fun flowEstimate(level: String) = "FLOW $level"
        override fun lastReport(level: String, day: String) = "REPORT $level $day"
        override fun confirmTheDayBefore() = "CONFIRM"
        override fun sharedGear(items: String) = "SHARED $items"
        override fun guestsBring(items: String) = "BRING $items"
        override fun guestsProvided(items: String) = "PROVIDED $items"
        override fun sheet(url: String) = "SHEET $url"
        override fun outingLink(url: String) = "LINK $url"
        override fun back(name: String, time: String) = "BACKMSG $name $time"
        override fun delay(name: String, alertTime: String, number: String) = "DELAY $name $alertTime $number"
    }

    @Test
    fun `the outing's link is made by the server, kept with the outing, and said outdated when the plan changes`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.confirm()
        viewModel.prepareLink(LinkUse.Share(asRoute = false))
        advanceUntilIdle()

        val prepared = viewModel.uiState.value.preparedLink!!
        assertEquals("https://dc-app.fr/s/k3F9x2pQa", prepared.url)
        assertTrue(prepared.isShort)
        val link = outingRepository.outings.value.single().choices!!.link!!
        assertTrue(link.isOwn)
        assertEquals("k3F9x2pQa", link.code)
        assertFalse(viewModel.uiState.value.ownLinkOutdated)
        viewModel.linkHandled()

        viewModel.selectGroupSize(6)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.ownLinkOutdated)
        viewModel.prepareLink(LinkUse.Refresh)
        advanceUntilIdle()
        // The same link, updated: those who have it see the new plan.
        assertEquals("k3F9x2pQa", shares.published.last().second)
        assertFalse(viewModel.uiState.value.ownLinkOutdated)
        val sent = (shares.published.last().first as SharedContent.Outing).outing
        assertEquals(6, sent.groupSize)
        assertEquals(LocalDate.of(2026, 7, 14), sent.date)
        assertEquals(LocalTime.of(8, 15), sent.summary.meet)
        assertNull(sent.place)
    }

    @Test
    fun `without the server's links, a route link carries the outing whole, without day nor timing`() = runTest {
        shares.available.value = false
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.prepareLink(LinkUse.Share(asRoute = true))
        advanceUntilIdle()

        val prepared = viewModel.uiState.value.preparedLink!!
        assertFalse(prepared.isShort)
        val parsed = AppLinks("dc-app.fr").parse(prepared.url) as AppLink.OutingInLink
        val outing = ShareCodec.unpack(parsed.payload)!!
        assertNull(outing.date)
        assertNull(outing.timing)
        assertNull(outing.summary.meet)
        assertNull(viewModel.uiState.value.choices.link)
        assertTrue(shares.published.isEmpty())
    }

    @Test
    fun `an outing from someone's link is planned at once with their timing, and offers their changes`() = runTest {
        val shared = SharedOuting(
            canyonId = CANYON_ID,
            date = LocalDate.of(2026, 7, 16),
            anchorTime = LocalTime.of(7, 30),
            groupSize = 4,
            groupLevel = GroupLevel.AUTONOMOUS,
            timing = SharedTiming(OutingSettings(prepMinutes = 40), null),
            summary = SharedOutingSummary(listOf("Riolan")),
        )
        val payload = ShareCodec.pack(shared)
        val viewModel = viewModel(
            shared = mapOf(
                "sharedPayload" to payload,
                "sharedCode" to "k3F9x2pQa",
                "sharedVersion" to 1,
                "sharedPlan" to true,
            ),
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(OutingStage.PLANNED, state.stage)
        assertTrue(state.addedFromLink)
        // 7:30 at the parking, then the sender's 40 min to gear up, not this phone's 20.
        assertEquals(LocalDateTime.of(2026, 7, 16, 8, 10), state.schedule!!.walkStart)
        val kept = outingRepository.outings.value.single()
        assertEquals(OutingLink("k3F9x2pQa", 1, isOwn = false), kept.choices!!.link)

        // The same link opened again: the outing kept is opened, not a second one.
        viewModel(shared = mapOf("sharedPayload" to payload, "sharedCode" to "k3F9x2pQa", "sharedVersion" to 1, "sharedPlan" to true))
        advanceUntilIdle()
        assertEquals(1, outingRepository.outings.value.size)

        // Reopened: the sender moved the meeting, the plan offers it and keeps this phone's own choices.
        shares.received = ReceivedShare("k3F9x2pQa", 2, SharedContent.Outing(shared.copy(anchorTime = LocalTime.of(8, 0))))
        val reopened = viewModel(outingId = kept.id)
        advanceUntilIdle()
        assertEquals(2, reopened.uiState.value.linkUpdate?.version)
        reopened.selectAlertMargin(3)
        reopened.applyLinkUpdate()
        advanceUntilIdle()
        val updated = outingRepository.outings.value.single().choices!!
        assertEquals(LocalTime.of(8, 0), updated.anchorTime)
        assertEquals(3, updated.alertMarginHours)
        assertEquals(2, updated.link?.version)
        assertNull(reopened.uiState.value.linkUpdate)
    }

    private val shares = FakeShareRepository()

    @Test
    fun `the forecast kept on the phone shows while the network answers, then stays when it fails`() = runTest {
        val kept = forecast(maxC = 21.0)
        val failing = CompletableDeferred<Result<CanyonWeather>>()
        val viewModel = viewModel(date = DAY, keptWeather = kept, remoteWeather = failing)
        advanceUntilIdle()

        assertEquals(21.0, viewModel.uiState.value.dayWeather?.temperatureMaxC)
        assertEquals(kept.fetchedAt, viewModel.uiState.value.forecastAt)
        assertTrue(viewModel.uiState.value.isWeatherLoading)

        failing.complete(Result.failure(AppException(AppError.DataUnavailable)))
        advanceUntilIdle()
        assertEquals(21.0, viewModel.uiState.value.dayWeather?.temperatureMaxC)
        assertFalse(viewModel.uiState.value.isWeatherLoading)

        val answering = CompletableDeferred(Result.success(forecast(maxC = 18.0)))
        val online = viewModel(date = DAY, keptWeather = kept, remoteWeather = answering)
        advanceUntilIdle()
        assertEquals(18.0, online.uiState.value.dayWeather?.temperatureMaxC)
    }

    private fun estimate(date: LocalDate) = DailyDebitPrediction(
        date = date,
        horizonDays = 1,
        level = PredictedDebitLevel.HIGH,
        probabilities = emptyMap(),
        highThreshold = 0.5,
        ordinalLevel = NiveauDebit.GROS,
    )

    private fun forecast(maxC: Double) = CanyonWeather(
        target = WeatherTarget(43.95, 6.9, WeatherLocationSource.UNKNOWN),
        timezone = "Europe/Paris",
        fetchedAt = clock.instant(),
        daily = listOf(DailyWeather(DAY, weatherCode = 1, temperatureMaxC = maxC)),
    )

    private fun viewModel(
        outingId: Long = 0,
        date: LocalDate? = null,
        stayId: Long = 0,
        chains: List<CanyonChain> = emptyList(),
        /** Where the parking of canyon 42 is: in mainland France by default. */
        parking: Pair<Double, Double> = 43.95 to 6.9,
        /** The flow reports of canyon 42 kept on the phone. */
        reports: List<Debit> = emptyList(),
        /** An outing from someone's link: sharedPayload, sharedCode, sharedVersion, sharedPlan. */
        shared: Map<String, Any?> = emptyMap(),
        /** The forecast kept on the phone, and the one of the network when there is one. */
        keptWeather: CanyonWeather? = null,
        remoteWeather: CompletableDeferred<Result<CanyonWeather>>? = null,
    ): OutingPlanViewModel {
        val canyonRepository = mockk<CanyonRepository> {
            coEvery { getChainsFrom(any()) } answers { chains.filter { it.fromCanyonId == firstArg<Int>() } }
            coEvery { getCanyonPreview(44) } returns Result.failure(IllegalStateException("Not in the catalog"))
            coEvery { getCanyonPreview(42) } returns Result.success(
                CanyonDetail(
                    canyon = Canyon(
                        id = 42, nom = "Riolan", nomComplet = "Riolan", pays = "France", commune = "Sigale", cotation = "v4a4III",
                        url = "https://example.test/42", tempsApproche = "30min", tempsDescente = "2h", tempsRetour = "1h", cordeMin = 60,
                    ),
                    geoPoints = listOf(
                        GeoPoint(canyonId = 42, type = GeoPointType.PARKING_AMONT, latitude = parking.first, longitude = parking.second),
                    ),
                ),
            )
            coEvery { getCanyonPreview(43) } returns Result.success(
                CanyonDetail(
                    canyon = Canyon(
                        id = 43, nom = "Riolan aval", nomComplet = "Riolan aval", pays = "France", commune = "Sigale", cotation = "v3a3II",
                        url = "https://example.test/43", tempsApproche = "10min", tempsDescente = "1h", tempsRetour = "20min",
                        cordeMin = 30, navette = "4km",
                    ),
                    geoPoints = listOf(
                        GeoPoint(canyonId = 43, type = GeoPointType.PARKING_AMONT, latitude = 43.96, longitude = 6.9),
                        GeoPoint(canyonId = 43, type = GeoPointType.PARKING_AVAL, latitude = 43.97, longitude = 6.92),
                    ),
                ),
            )
            every { observeSearchCatalog() } returns flowOf(
                listOf(searchItem(42, "Riolan", 43.95, 6.9), searchItem(43, "Riolan aval", 43.96, 6.9), searchItem(44, "Loin", 44.4, 6.9)),
            )
        }
        val weather = mockk<WeatherRepository> {
            coEvery { getCachedCanyonWeather(42) } returns keptWeather
            coEvery { getCanyonWeather(any()) } coAnswers { requireNotNull(remoteWeather).await() }
        }
        val predictions = mockk<DebitPredictionRepository> {
            coEvery { getCachedPredictions(42) } returns null
            every { observeServerEstimates(any(), any()) } answers {
                flowOf(firstArg<List<Int>>().associateWith { estimate(secondArg()) })
            }
            coEvery { getPredictions(any()) } returns Result.failure(AppException(AppError.DataUnavailable))
        }
        val debits = mockk<DebitRepository> {
            every { observeLatestKnownDebits(setOf(42)) } returns flowOf(emptyMap())
            every { getDebitsForCanyon(42) } returns flowOf(Result.success(reports))
        }
        val connectivity = mockk<ConnectivityObserver> { every { isCurrentlyOnline() } returns (remoteWeather != null) }
        val online = mockk<ConnectivityObserver> { every { isCurrentlyOnline() } returns true }
        return OutingPlanViewModel(
            savedStateHandle = SavedStateHandle(
                listOfNotNull(
                    "canyonId" to CANYON_ID,
                    "outingId" to outingId,
                    "stayId" to stayId,
                    date?.let { "date" to it.toString() },
                ).toMap() + shared,
            ),
            getCanyonPreviewUseCase = GetCanyonPreviewUseCase(canyonRepository),
            canyonRepository = canyonRepository,
            getCanyonWeatherUseCase = GetCanyonWeatherUseCase(weather),
            getCanyonDebitPredictionsUseCase = GetCanyonDebitPredictionsUseCase(predictions),
            vigilanceRepository = mockk(relaxUnitFun = true) {
                every { observe(any()) } returns flowOf(null)
                coEvery { refreshIfOlderThan(any()) } returns mockk(relaxed = true)
            },
            debitRepository = debits,
            outingRepository = outingRepository,
            canyonNotesRepository = canyonNotesRepository,
            endOutingUseCase = EndOutingUseCase(outingRepository, logbookRepository, clock),
            placeRepository = placeRepository,
            stayRepository = stayRepository,
            outingPreferencesRepository = preferences,
            getPersonalPaceUseCase = GetPersonalPaceUseCase(logbookRepository, canyonRepository),
            getDriveTimeUseCase = GetDriveTimeUseCase(driveTimeRepository, online),
            driveTimeRepository = driveTimeRepository,
            connectivityObserver = connectivity,
            shareRepository = shares,
            appLinks = AppLinks("dc-app.fr"),
            seasonalityRepository = object : SeasonalityRepository {
                override suspend fun get(canyonId: Int): CanyonSeasonality? = null
            },
            clock = clock,
        )
    }

    /** The server's short links: [available] like the manifest says, [received] what a link holds now. */
    private class FakeShareRepository : ShareRepository {
        val available = MutableStateFlow(true)
        val published = mutableListOf<Pair<SharedContent, String?>>()
        var received: ReceivedShare? = null

        override fun observeAvailable() = available

        override suspend fun publish(content: SharedContent, code: String?): Result<PublishedShare> {
            published += content to code
            val made = code ?: "k3F9x2pQa"
            return Result.success(PublishedShare(made, "https://dc-app.fr/s/$made", published.size))
        }

        override suspend fun fetch(code: String): Result<ReceivedShare> =
            received?.let { Result.success(it) } ?: Result.failure(AppException(AppError.NotFound))

        override suspend fun delete(code: String): Result<Unit> = Result.success(Unit)
    }

    private fun searchItem(id: Int, name: String, latitude: Double, longitude: Double) = CanyonSearchItem(
        id = id,
        nom = name,
        nomComplet = name,
        pays = "France",
        cotation = "v3a3II",
        cotationRating = CotationRating.parse("v3a3II"),
        representativeLat = latitude,
        representativeLng = longitude,
        url = "https://example.test/$id",
        searchableText = name.normalizeForSearch(),
        normalizedNom = name.normalizeForSearch(),
        normalizedNomComplet = name.normalizeForSearch(),
    )

    private companion object {
        /** An Int: in a map with the Long outing id, a bare 42 would be read as a Long. */
        const val CANYON_ID: Int = 42
    }
}

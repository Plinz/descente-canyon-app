package fr.descentecanyon.app.ui.canyon

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.AppException
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.model.BibliographyEntry
import fr.descentecanyon.app.domain.model.BibliographyKind
import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonEdfPracticability
import fr.descentecanyon.app.domain.model.CanyonPhoto
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.CanyonWatershed
import fr.descentecanyon.app.domain.model.CanyonWeather
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.EdfPracticabilityCondition
import fr.descentecanyon.app.domain.model.EdfPracticabilityReference
import fr.descentecanyon.app.domain.model.EdfPracticabilitySample
import fr.descentecanyon.app.domain.model.GeoBounds
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.NextCanyon
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.NotificationCenterState
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.Regulation
import fr.descentecanyon.app.domain.model.VigilanceBulletin
import fr.descentecanyon.app.domain.model.VigilanceDepartment
import fr.descentecanyon.app.domain.model.WeatherLocationSource
import fr.descentecanyon.app.domain.model.WeatherTarget
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.CanyonNotesRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import fr.descentecanyon.app.domain.repository.EdfPracticabilityRepository
import fr.descentecanyon.app.domain.repository.FavoritesRepository
import fr.descentecanyon.app.domain.repository.ForumUserRepository
import fr.descentecanyon.app.domain.repository.NotificationCenterRepository
import fr.descentecanyon.app.domain.repository.PhotoRepository
import fr.descentecanyon.app.domain.repository.RecentCanyonsRepository
import fr.descentecanyon.app.domain.repository.SeasonalityRepository
import fr.descentecanyon.app.domain.repository.VigilanceRepository
import fr.descentecanyon.app.domain.repository.WeatherRepository
import fr.descentecanyon.app.domain.usecase.DownloadPhotoForOfflineUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonDebitPredictionsUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonDetailUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonEdfPracticabilityUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonPreviewUseCase
import fr.descentecanyon.app.domain.usecase.GetCanyonWeatherUseCase
import fr.descentecanyon.app.domain.usecase.GetNearbyCanyonsUseCase
import fr.descentecanyon.app.domain.usecase.ToggleFavoriteUseCase
import fr.descentecanyon.app.testutil.FakeOutingRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import fr.descentecanyon.app.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.net.SocketTimeoutException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class CanyonDetailViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private var now = Instant.parse("2026-07-14T06:00:00Z")
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = fixed(now, zone)
        override fun instant() = now
    }
    private val estimateUpdates = MutableSharedFlow<Unit>()
    private val canyonRepository = mockk<CanyonRepository>()
    private val favoritesRepository = mockk<FavoritesRepository>()
    private val photoRepository = mockk<PhotoRepository>()
    private val debitRepository = mockk<DebitRepository>()
    private val debitPredictionRepository = mockk<DebitPredictionRepository> {
        every { observeServerEstimates(any(), any()) } returns flowOf(emptyMap())
        every { observeUpdates() } returns estimateUpdates
    }
    private val weatherRepository = mockk<WeatherRepository>()
    private val edfPracticabilityRepository = mockk<EdfPracticabilityRepository>()
    private val connectivityObserver = mockk<ConnectivityObserver>()
    private val notificationCenterRepository = mockk<NotificationCenterRepository>()
    private val forumUserRepository = mockk<ForumUserRepository> {
        coEvery { findMembers(any()) } returns emptySet()
    }
    private val recentCanyonsRepository = mockk<RecentCanyonsRepository>(relaxUnitFun = true)
    private val personalNote = MutableStateFlow<String?>(null)
    private val canyonNotesRepository = mockk<CanyonNotesRepository>(relaxUnitFun = true) {
        every { observeNote(any()) } returns personalNote
    }
    private val logbook = MutableStateFlow<List<LogbookEntry>>(emptyList())
    private val outingRepository = FakeOutingRepository()
    private val logbookRepository = mockk<fr.descentecanyon.app.domain.repository.LogbookRepository>(relaxUnitFun = true) {
        every { observeForCanyon(any()) } returns logbook
        coEvery { knownCompanions() } returns listOf("Paul", "Léa")
    }
    private val appServerRepository = mockk<AppServerRepository> {
        coEvery { refreshIfOlderThan(any()) } returns Result.success(Unit)
    }
    private val getCanyonPreviewUseCase = GetCanyonPreviewUseCase(canyonRepository)
    private val getCanyonDetailUseCase = GetCanyonDetailUseCase(canyonRepository)
    private val getCanyonWeatherUseCase = GetCanyonWeatherUseCase(weatherRepository)
    private val getCanyonEdfPracticabilityUseCase = GetCanyonEdfPracticabilityUseCase(edfPracticabilityRepository)
    private val vigilance = MutableStateFlow<CanyonVigilance?>(null)
    private val vigilanceRepository = mockk<VigilanceRepository> {
        every { observe(listOf(42)) } returns vigilance
        every { observe(neq(listOf(42))) } returns flowOf(null)
        coEvery { refreshIfOlderThan(any()) } returns Result.success(Unit)
    }
    private val getCanyonDebitPredictionsUseCase = GetCanyonDebitPredictionsUseCase(debitPredictionRepository)
    private val toggleFavoriteUseCase = ToggleFavoriteUseCase(favoritesRepository)
    private val downloadPhotoForOfflineUseCase = DownloadPhotoForOfflineUseCase(photoRepository)

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `preview loads before full detail`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(
            detail().copy(canyon = detail().canyon.copy(nom = "Preview")),
        )
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals("Riolan", viewModel.uiState.value.canyonDetail?.canyon?.nom)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `only the report authors who are site members are offered a profile`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        val reports = listOf(
            Debit(canyonId = 42, date = java.time.LocalDate.of(2026, 3, 28), niveau = NiveauDebit.GROS, auteur = "Pierre, Paul et Jacques"),
            Debit(canyonId = 42, date = java.time.LocalDate.of(2026, 3, 27), niveau = NiveauDebit.CORRECT, auteur = "alice"),
        )
        every { debitRepository.getDebitsForCanyon(42) } returns flowOf(Result.success(reports))
        coEvery { forumUserRepository.findMembers(listOf("Pierre, Paul et Jacques", "alice")) } returns setOf("alice")

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(setOf("alice"), viewModel.uiState.value.memberAuthors)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `full detail keeps bibliography and regulations after loading completes`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(
            detail().copy(canyon = detail().canyon.copy(nom = "Preview")),
        )
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.canyonDetail?.bibliography?.size)
        assertEquals(1, viewModel.uiState.value.canyonDetail?.regulations?.size)
        assertNotNull(viewModel.uiState.value.weather)
        assertNotNull(viewModel.uiState.value.predictions)
        assertFalse(viewModel.uiState.value.isLoadingPhotos)
        assertFalse(viewModel.uiState.value.isLoadingDebits)
        assertFalse(viewModel.uiState.value.isLoadingWeather)
        assertFalse(viewModel.uiState.value.isLoadingPredictions)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `download photo updates local path and transient message`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        coEvery { photoRepository.downloadPhoto(8) } returns Result.success("/tmp/photo.jpg")

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.downloadPhoto(8)
        advanceUntilIdle()

        assertEquals("/tmp/photo.jpg", viewModel.uiState.value.canyonDetail?.photos?.first()?.localPath)
        assertEquals(UiText.res(R.string.photo_downloaded), viewModel.uiState.value.transientMessage)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `weather failure keeps canyon detail available`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        coEvery {
            weatherRepository.getCanyonWeather(any())
        } returns Result.failure(SocketTimeoutException("Request timeout has expired"))

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals("Riolan", viewModel.uiState.value.canyonDetail?.canyon?.nom)
        assertEquals(UiText.res(R.string.weather_load_error_network), viewModel.uiState.value.weatherError)
        assertFalse(viewModel.uiState.value.isLoadingWeather)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `weather failure shows the last downloaded forecast when there is one`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        coEvery { weatherRepository.getCanyonWeather(any()) } returns Result.failure(SocketTimeoutException("timeout"))
        coEvery { weatherRepository.getCachedCanyonWeather(42) } returns weather().copy(isFromCache = true)

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.value.weather?.isFromCache)
        assertEquals(null, viewModel.uiState.value.weatherError)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `offline the cached forecast is shown without trying the network`() = runTest {
        stubBaseState()
        every { connectivityObserver.observe() } returns flowOf(false)
        every { connectivityObserver.isCurrentlyOnline() } returns false

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        coEvery { weatherRepository.getCachedCanyonWeather(42) } returns weather().copy(isFromCache = true)

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.value.weather?.isFromCache)
        coVerify(exactly = 0) { weatherRepository.getCanyonWeather(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a canyon without any position asks neither the weather nor the flow estimate`() = runTest {
        stubBaseState()
        val unlocated = detail().copy(geoPoints = emptyList())
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(unlocated)
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(unlocated)

        val viewModel = createViewModel()

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoadingWeather || state.isLoadingPredictions)
        assertNull(state.weatherError)
        assertNull(state.predictionError)
        coVerify(exactly = 0) { weatherRepository.getCanyonWeather(any()) }
        coVerify(exactly = 0) { debitPredictionRepository.getPredictions(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `nearby canyons come with their last known report and today's estimate`() = runTest {
        stubBaseState()
        val today = LocalDate.of(2026, 7, 14)
        val estimate = predictions().predictions.single().copy(date = today, ordinalLevel = NiveauDebit.GROS)
        every { debitPredictionRepository.observeServerEstimates(listOf(7), today) } returns flowOf(mapOf(7 to estimate))

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())

        val viewModel = createViewModel()

        advanceUntilIdle()

        val nearby = viewModel.uiState.value.nearbyCanyons
        assertEquals(listOf(7), nearby.map { it.summary.id })
        assertEquals(NiveauDebit.CORRECT, nearby.single().summary.dernierDebit)
        assertEquals(mapOf(7 to estimate), viewModel.uiState.value.nearbyEstimates)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the estimate is computed again once the reports read from the site bring new ones`() = runTest {
        stubBaseState()
        val saved = detail().debits
        val reports = MutableStateFlow(Result.success(saved))
        every { debitRepository.getDebitsForCanyon(42) } returns reports
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())

        val viewModel = createViewModel()
        advanceUntilIdle()
        coVerify(exactly = 1) { debitPredictionRepository.getPredictions(any()) }

        // The site had a report of yesterday the list saved on the phone did not have.
        val fresh = saved + Debit(canyonId = 42, date = java.time.LocalDate.of(2026, 3, 27), niveau = NiveauDebit.GROS)
        reports.value = Result.success(fresh)
        advanceUntilIdle()

        coVerify(exactly = 1) { debitPredictionRepository.getPredictions(match { it.debits == fresh }) }
        assertEquals(fresh, viewModel.uiState.value.canyonDetail?.debits)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `prediction timeout shows friendly message instead of raw timeout`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        coEvery {
            debitPredictionRepository.getPredictions(any())
        } returns Result.failure(SocketTimeoutException("Request timeout has expired"))

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals(
            UiText.res(R.string.prediction_load_error_network),
            viewModel.uiState.value.predictionError,
        )
        assertFalse(viewModel.uiState.value.isLoadingPredictions)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `detail refresh failure keeps preview content available`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.failure(IllegalStateException("boom"))

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals("Riolan", viewModel.uiState.value.canyonDetail?.canyon?.nom)
        assertEquals(UiText.res(R.string.canyon_detail_load_error), viewModel.uiState.value.transientMessage)
        assertEquals(null, viewModel.uiState.value.error)
        assertNotNull(viewModel.uiState.value.weather)
        assertNotNull(viewModel.uiState.value.predictions)
        assertFalse(viewModel.uiState.value.isRefreshingDetail)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `edf status loads when a mapping exists`() = runTest {
        stubBaseState()

        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        every { edfPracticabilityRepository.getReference(42) } returns EdfPracticabilityReference(
            practicabilityId = 40746706,
            sourceUrl = "https://mariviereetmoi.edf.fr/#/map/place/PRACTICABILITY/40746706",
        )
        coEvery { edfPracticabilityRepository.getStatus(42) } returns Result.success(edfStatus())

        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals(EdfPracticabilityCondition.APPROPRIATE, viewModel.uiState.value.edfStatus?.state)
        assertFalse(viewModel.uiState.value.isLoadingEdfStatus)
        assertEquals(null, viewModel.uiState.value.edfStatusError)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `back on the page after a while, the weather, the dam and the estimate are read again, not before`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        every { edfPracticabilityRepository.getReference(42) } returns EdfPracticabilityReference(40746706, "https://mariviereetmoi.edf.fr")
        coEvery { edfPracticabilityRepository.getStatus(42) } returns Result.success(edfStatus())
        coEvery { weatherRepository.getCanyonWeather(any()) } answers { Result.success(weather().copy(fetchedAt = now)) }
        val viewModel = createViewModel()
        advanceUntilIdle()

        now = now.plus(Duration.ofMinutes(10))
        viewModel.onResumed()
        advanceUntilIdle()
        coVerify(exactly = 1) { weatherRepository.getCanyonWeather(any()) }
        coVerify(exactly = 1) { edfPracticabilityRepository.getStatus(42) }

        now = now.plus(Duration.ofMinutes(25))
        coEvery { edfPracticabilityRepository.getStatus(42) } returns Result.failure(SocketTimeoutException())
        viewModel.onResumed()
        advanceUntilIdle()
        coVerify(exactly = 2) { weatherRepository.getCanyonWeather(any()) }
        coVerify(exactly = 2) { edfPracticabilityRepository.getStatus(42) }
        assertEquals(now, viewModel.uiState.value.weather?.fetchedAt)
        // The status read before stays, with the error.
        assertEquals(EdfPracticabilityCondition.APPROPRIATE, viewModel.uiState.value.edfStatus?.state)
        assertNotNull(viewModel.uiState.value.edfStatusError)

        // Pulling the page down reads them again at once.
        viewModel.loadCanyon(42)
        advanceUntilIdle()
        coVerify(exactly = 3) { weatherRepository.getCanyonWeather(any()) }
        coVerify(exactly = 3) { edfPracticabilityRepository.getStatus(42) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `an estimate that arrives after the page stopped waiting is shown`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        coEvery { debitPredictionRepository.getPredictions(any()) } returns Result.failure(SocketTimeoutException())
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.predictionError)

        coEvery { debitPredictionRepository.getCachedPredictions(42) } returns predictions()
        estimateUpdates.emit(Unit)
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.predictions)
        assertNull(viewModel.uiState.value.predictionError)
    }

    @Test
    fun `base detail merge preserves an already loaded watershed`() {
        val merged = mergeBaseCanyonDetail(
            newDetail = detail(),
            currentDetail = detail().copy(watershed = watershed()),
        )

        assertEquals(12.5, merged.watershed?.areaKm2)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `opening a canyon records it once in the recently viewed list`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())

        createViewModel()
        advanceUntilIdle()

        coVerify(exactly = 1) { recentCanyonsRepository.recordView(42) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `personal note is shown and saved`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        val viewModel = createViewModel()

        personalNote.value = "Corde de 2 x 40 m suffisante"
        advanceUntilIdle()
        viewModel.savePersonalNote("Parking payant")
        advanceUntilIdle()

        assertEquals("Corde de 2 x 40 m suffisante", viewModel.uiState.value.personalNote)
        coVerify { canyonNotesRepository.saveNote(42, "Parking payant") }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the outing planned in the canyon, even as the second of the day, is the one the page opens`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        fun at(hour: Int) = Instant.parse("2026-07-14T00:00:00Z").plus(Duration.ofHours(hour.toLong()))
        // Long past: forgotten. Then an outing elsewhere, and one going down this canyon after another.
        outingRepository.save(PlannedOuting(42, "Riolan", at(-40), at(-36), at(-34)))
        outingRepository.save(PlannedOuting(7, "Aiglun", at(9), at(12), at(14)))
        val chained = PlannedOuting(
            7,
            "Aiglun",
            at(33),
            at(38),
            at(40),
            choices = OutingChoices(LocalDate.of(2026, 7, 15), LocalTime.of(9, 0), nextCanyons = listOf(NextCanyon(42, "Riolan"))),
        )
        val chainedId = outingRepository.save(chained)

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(chainedId, viewModel.uiState.value.plannedOuting?.id)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `outings of the canyon are shown, saved for it and deleted`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        val viewModel = createViewModel()
        val outing = LogbookEntry(id = 3, canyonId = 42, canyonName = "Riolan", date = LocalDate.of(2026, 7, 14), companions = "Paul")

        logbook.value = listOf(outing)
        advanceUntilIdle()
        viewModel.saveLogbookEntry(outing.copy(canyonId = 0, durationMinutes = 250))
        viewModel.deleteLogbookEntry(3)
        advanceUntilIdle()

        assertEquals(listOf(outing), viewModel.uiState.value.logbook)
        assertEquals(listOf("Paul", "Léa"), viewModel.uiState.value.knownCompanions)
        coVerify { logbookRepository.save(outing.copy(durationMinutes = 250)) }
        coVerify { logbookRepository.delete(3) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a canyon added in the app that the catalog lacks is asked to the server once, then shown`() = runTest {
        val appCanyon = AppCanyons.FIRST_ID + 12
        stubBaseState(appCanyon)
        var serverChecked = false
        coEvery { appServerRepository.refreshIfOlderThan(any()) } answers {
            serverChecked = true
            Result.success(Unit)
        }
        coEvery { canyonRepository.getCanyonPreview(appCanyon) } answers {
            if (serverChecked) Result.success(detail(appCanyon)) else Result.failure(AppException(AppError.NotFound))
        }
        coEvery { canyonRepository.getCanyonDetail(appCanyon) } answers {
            if (serverChecked) Result.success(detail(appCanyon)) else Result.failure(AppException(AppError.NotFound))
        }

        val viewModel = createViewModel(appCanyon)
        advanceUntilIdle()

        assertEquals(appCanyon, viewModel.uiState.value.canyonDetail?.canyon?.id)
        assertEquals(null, viewModel.uiState.value.error)
        coVerify(exactly = 1) { appServerRepository.refreshIfOlderThan(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a canyon added in the app that the server does not bring yet says it comes with the next update`() = runTest {
        val appCanyon = AppCanyons.FIRST_ID + 12
        stubBaseState(appCanyon)
        coEvery { canyonRepository.getCanyonPreview(appCanyon) } returns Result.failure(AppException(AppError.NotFound))
        coEvery { canyonRepository.getCanyonDetail(appCanyon) } returns Result.failure(AppException(AppError.NotFound))

        val viewModel = createViewModel(appCanyon)
        advanceUntilIdle()

        assertEquals(UiText.res(R.string.canyon_not_in_catalog), viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isLoading)
        coVerify(exactly = 1) { appServerRepository.refreshIfOlderThan(any()) }

        viewModel.loadCanyon(appCanyon)
        advanceUntilIdle()
        coVerify(exactly = 1) { appServerRepository.refreshIfOlderThan(any()) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the vigilance kept shows on opening, then the newer one`() = runTest {
        stubBaseState()
        coEvery { canyonRepository.getCanyonPreview(42) } returns Result.success(detail())
        coEvery { canyonRepository.getCanyonDetail(42) } returns Result.success(detail())
        val department = VigilanceDepartment("Haute-Savoie", "https://vigilance.meteofrance.fr/fr/haute-savoie")
        vigilance.value = CanyonVigilance(listOf(department), VigilanceBulletin(Instant.MIN, Instant.MIN, Instant.MIN, emptyList()))
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(vigilance.value, viewModel.uiState.value.vigilance)

        val newer = VigilanceBulletin(Instant.EPOCH, Instant.EPOCH, Instant.EPOCH, emptyList())
        vigilance.value = CanyonVigilance(listOf(department), newer)
        advanceUntilIdle()
        assertEquals(newer, viewModel.uiState.value.vigilance?.bulletin)
    }

    private fun createViewModel(canyonId: Int = 42): CanyonDetailViewModel = CanyonDetailViewModel(
        savedStateHandle = SavedStateHandle(mapOf("canyonId" to canyonId)),
        getCanyonPreviewUseCase = getCanyonPreviewUseCase,
        getCanyonDetailUseCase = getCanyonDetailUseCase,
        toggleFavoriteUseCase = toggleFavoriteUseCase,
        canyonRepository = canyonRepository,
        favoritesRepository = favoritesRepository,
        notificationCenterRepository = notificationCenterRepository,
        connectivityObserver = connectivityObserver,
        conditions = CanyonConditionsController(
            getCanyonWeatherUseCase = getCanyonWeatherUseCase,
            getCanyonEdfPracticabilityUseCase = getCanyonEdfPracticabilityUseCase,
            getCanyonDebitPredictionsUseCase = getCanyonDebitPredictionsUseCase,
            vigilanceRepository = vigilanceRepository,
            connectivityObserver = connectivityObserver,
            shownPredictions = ShownPredictions(),
            clock = clock,
        ),
        media = CanyonMediaController(
            photoRepository = photoRepository,
            debitRepository = debitRepository,
            downloadPhotoForOfflineUseCase = downloadPhotoForOfflineUseCase,
            connectivityObserver = connectivityObserver,
            forumUserRepository = forumUserRepository,
        ),
        recentCanyonsRepository = recentCanyonsRepository,
        canyonNotesRepository = canyonNotesRepository,
        getNearbyCanyonsUseCase = GetNearbyCanyonsUseCase(canyonRepository, debitRepository),
        logbookRepository = logbookRepository,
        outingRepository = outingRepository,
        appServerRepository = appServerRepository,
        seasonalityRepository = object : SeasonalityRepository {
            override suspend fun get(canyonId: Int): CanyonSeasonality? = null
        },
        debitPredictionRepository = debitPredictionRepository,
        clock = clock,
    )

    private fun stubBaseState(id: Int = 42) {
        every { canyonRepository.observeWatershed(id) } returns flowOf(null)
        coEvery { canyonRepository.getWatershedGeometry(id) } returns null
        coEvery { weatherRepository.getCanyonWeather(any()) } returns Result.success(weather())
        every { edfPracticabilityRepository.getReference(id) } returns null
        coEvery { debitPredictionRepository.getPredictions(any()) } returns Result.success(predictions())
        every { photoRepository.observePhotos(id) } returns flowOf(detail().photos)
        every { photoRepository.observeChosenHeroPhoto(id) } returns flowOf(null)
        coEvery { photoRepository.refreshPhotos(id, any()) } returns Result.success(detail().photos)
        coEvery { photoRepository.downloadPhoto(8) } returns Result.success("/tmp/photo.jpg")
        every { debitRepository.getDebitsForCanyon(id) } returns flowOf(Result.success(detail().debits))
        coEvery { debitRepository.refreshDebits(id, any()) } returns Result.success(detail().debits)
        every { favoritesRepository.isFavorite(id) } returns flowOf(false)
        every { notificationCenterRepository.observeIsCanyonFollowed(id) } returns flowOf(false)
        coEvery { notificationCenterRepository.toggleCanyonFollow(any(), any(), any()) } returns Unit
        every { connectivityObserver.observe() } returns flowOf(true)
        every { connectivityObserver.isCurrentlyOnline() } returns true
        coEvery { weatherRepository.getCachedCanyonWeather(id) } returns null
        coEvery { debitPredictionRepository.getCachedPredictions(id) } returns null
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                searchItem(id = id, name = "Riolan", latitude = 43.95, longitude = 6.90),
                searchItem(id = 7, name = "Bollinette", latitude = 43.96, longitude = 6.92),
                searchItem(id = 8, name = "Lointain", latitude = 45.50, longitude = 6.90),
            ),
        )
        every { debitRepository.observeLatestKnownDebits(setOf(7)) } returns flowOf(
            mapOf(7 to Debit(canyonId = 7, date = java.time.LocalDate.of(2026, 3, 25), niveau = NiveauDebit.CORRECT)),
        )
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
        url = "/canyoning/canyon/$id/$name.html",
        searchableText = name.lowercase(),
        normalizedNom = name.lowercase(),
        normalizedNomComplet = name.lowercase(),
    )

    private fun detail(id: Int = 42) = CanyonDetail(
        canyon = Canyon(
            id = id,
            nom = "Riolan",
            nomComplet = "Canyon du Riolan",
            pays = "France",
            commune = "Sigale",
            cotation = "v4a4III",
            url = "/canyoning/canyon/42/riolan.html",
        ),
        geoPoints = listOf(GeoPoint(canyonId = 42, type = GeoPointType.ENTREE, latitude = 43.95, longitude = 6.90)),
        photos = listOf(
            CanyonPhoto(
                id = 8,
                canyonId = 42,
                url = "https://example.test/photo.jpg",
                thumbnailUrl = "https://example.test/thumb.jpg",
            ),
        ),
        bibliography = listOf(
            BibliographyEntry(
                id = "biblio-1",
                kind = BibliographyKind.RESOURCE,
                title = "Topo local",
            ),
        ),
        regulations = listOf(
            Regulation(
                id = 7,
                status = "actif",
                title = "Arrete prefectoral",
                textUrl = "https://example.test/reglementation",
            ),
        ),
        debits = listOf(
            Debit(
                canyonId = 42,
                date = java.time.LocalDate.of(2026, 3, 27),
                niveau = NiveauDebit.CORRECT,
                auteur = "alice",
            ),
        ),
    )

    private fun weather() = CanyonWeather(
        target = WeatherTarget(
            latitude = 43.75,
            longitude = 6.25,
            source = WeatherLocationSource.WATERSHED_CENTER,
        ),
        timezone = "UTC",
        fetchedAt = Instant.parse("2026-03-26T12:00:00Z"),
    )

    private fun predictions() = CanyonDebitPredictions(
        timezone = "UTC",
        computedAt = Instant.parse("2026-03-26T12:00:00Z"),
        predictions = listOf(
            DailyDebitPrediction(
                date = java.time.LocalDate.of(2026, 3, 26),
                horizonDays = 0,
                level = PredictedDebitLevel.MEDIUM,
                probabilities = mapOf(
                    PredictedDebitLevel.HIGH to 0.31,
                    PredictedDebitLevel.LOW to 0.18,
                    PredictedDebitLevel.MEDIUM to 0.51,
                ),
                highThreshold = 0.29,
            ),
        ),
    )

    private fun edfStatus() = CanyonEdfPracticability(
        practicabilityId = 40746706,
        title = "Canyon du Tech",
        amenagementTitle = "Lac le Tech",
        sourceUrl = "https://mariviereetmoi.edf.fr/#/map/place/PRACTICABILITY/40746706",
        state = EdfPracticabilityCondition.APPROPRIATE,
        lastSample = EdfPracticabilitySample(
            value = 1204.77,
            recordedAt = Instant.parse("2026-04-03T18:00:00Z"),
            condition = EdfPracticabilityCondition.APPROPRIATE,
        ),
        description = "Le risque de déversement est faible.",
    )

    private fun watershed() = CanyonWatershed(
        areaKm2 = 12.5,
        geometryJson = "{\"type\":\"Polygon\",\"coordinates\":[]}",
        bounds = GeoBounds(
            minLongitude = 6.0,
            minLatitude = 43.7,
            maxLongitude = 6.1,
            maxLatitude = 43.8,
        ),
    )
}

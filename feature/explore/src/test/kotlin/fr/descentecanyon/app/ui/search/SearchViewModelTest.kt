package fr.descentecanyon.app.ui.search

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.DriveTimeSource
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.domain.model.PlannedOuting
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.model.SearchSortField
import fr.descentecanyon.app.domain.model.SortDirection
import fr.descentecanyon.app.domain.model.Stay
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.repository.RecentCanyonsRepository
import fr.descentecanyon.app.domain.usecase.ChooseStayCanyonUseCase
import fr.descentecanyon.app.domain.usecase.SearchCanyonsUseCase
import fr.descentecanyon.app.testutil.FakeDriveTimeRepository
import fr.descentecanyon.app.testutil.FakeOutingRepository
import fr.descentecanyon.app.testutil.FakePlaceRepository
import fr.descentecanyon.app.testutil.FakePreferencesRepository
import fr.descentecanyon.app.testutil.FakeStayRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SearchViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val canyonRepository = mockk<CanyonRepository>()
    private val searchCanyonsUseCase = SearchCanyonsUseCase(canyonRepository, noOutings())
    private val recentCanyons = MutableStateFlow<List<CanyonSummary>>(emptyList())
    private val recentCanyonsRepository = mockk<RecentCanyonsRepository>(relaxUnitFun = true) {
        every { observeRecentCanyons(any()) } returns recentCanyons
    }
    private val preferences = FakePreferencesRepository()
    private val predictions = mockk<DebitPredictionRepository> {
        every { observeEstimates(any()) } returns flowOf(emptyMap())
        every { observeServerEstimates(any(), any()) } returns flowOf(emptyMap())
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `recently viewed canyons are offered and can be cleared`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(canyon(id = 1)))
        recentCanyons.value =
            listOf(CanyonSummary(id = 7, nom = "Riolan", pays = "France", cotation = "v4a4III", url = "https://example.test/7"))
        val viewModel =
            SearchViewModel(
                searchCanyonsUseCase,
                SavedStateHandle(),
                mainDispatcherRule.dispatcher,
                recentCanyonsRepository,
                stayChoice(),
                predictions,
                clock,
                preferences,
            )

        advanceTimeBy(250)
        advanceUntilIdle()
        viewModel.clearRecentCanyons()
        advanceUntilIdle()

        assertEquals(listOf(7), viewModel.uiState.value.recentCanyons.map { it.id })
        coVerify { recentCanyonsRepository.clear() }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `broad catalog is deferred while keeping available filters`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                canyon(id = 1, pays = "France", departement = "Ain"),
                canyon(id = 2, pays = "Espagne", departement = "Huesca"),
            ),
        )
        val viewModel =
            SearchViewModel(
                searchCanyonsUseCase,
                SavedStateHandle(),
                mainDispatcherRule.dispatcher,
                recentCanyonsRepository,
                stayChoice(),
                predictions,
                clock,
                preferences,
            )

        advanceTimeBy(250)
        advanceUntilIdle()

        assertEquals(emptyList<Int>(), viewModel.uiState.value.results.map { it.id })
        assertEquals(true, viewModel.uiState.value.isResultListDeferred)
        assertEquals(2, viewModel.uiState.value.totalResultsCount)
        assertEquals(listOf("Espagne", "France"), viewModel.uiState.value.zones.map { it.name })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `filters narrow results and changing country resets department`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                canyon(id = 1, pays = "France", departement = "Ain"),
                canyon(id = 2, pays = "France", departement = "Isere", isFavorite = true),
                canyon(id = 3, pays = "Espagne", departement = "Huesca"),
            ),
        )
        val viewModel =
            SearchViewModel(
                searchCanyonsUseCase,
                SavedStateHandle(),
                mainDispatcherRule.dispatcher,
                recentCanyonsRepository,
                stayChoice(),
                predictions,
                clock,
                preferences,
            )

        advanceTimeBy(250)
        advanceUntilIdle()
        viewModel.onCriteriaChanged(SearchCriteria(selectedCountry = "France", selectedDepartment = "Isere"))
        advanceTimeBy(250)
        advanceUntilIdle()

        assertEquals(listOf(2), viewModel.uiState.value.results.map { it.id })
        assertEquals(1, viewModel.uiState.value.scrollResetRequestId)

        viewModel.onCriteriaChanged(viewModel.uiState.value.criteria.copy(selectedCountry = "Espagne"))
        advanceTimeBy(250)
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.value.criteria.selectedDepartment)
        assertEquals(listOf(3), viewModel.uiState.value.results.map { it.id })
        assertEquals(2, viewModel.uiState.value.scrollResetRequestId)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `reselecting same sort toggles direction`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                canyon(id = 1, nom = "Alpha", interet = 2f),
                canyon(id = 2, nom = "Beta", interet = 4f),
            ),
        )
        val viewModel =
            SearchViewModel(
                searchCanyonsUseCase,
                SavedStateHandle(),
                mainDispatcherRule.dispatcher,
                recentCanyonsRepository,
                stayChoice(),
                predictions,
                clock,
                preferences,
            )

        advanceTimeBy(250)
        advanceUntilIdle()
        viewModel.onQueryChanged("al")
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.scrollResetRequestId)

        viewModel.onSortSelected(SearchSortField.NAME)
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(SortDirection.ASC, viewModel.uiState.value.criteria.sortDirection)
        assertEquals(listOf(1), viewModel.uiState.value.results.map { it.id })
        assertEquals(2, viewModel.uiState.value.scrollResetRequestId)

        // Picking the current field again changes nothing: the order has its own control.
        viewModel.onSortSelected(SearchSortField.NAME)
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(SortDirection.ASC, viewModel.uiState.value.criteria.sortDirection)
        assertEquals(2, viewModel.uiState.value.scrollResetRequestId)

        viewModel.onSortDirectionSelected(SortDirection.DESC)
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(SearchSortField.NAME, viewModel.uiState.value.criteria.sortField)
        assertEquals(SortDirection.DESC, viewModel.uiState.value.criteria.sortDirection)
        assertEquals(listOf(1), viewModel.uiState.value.results.map { it.id })
        assertEquals(3, viewModel.uiState.value.scrollResetRequestId)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `applied query change requests a list scroll reset`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                canyon(id = 1, nom = "Alpha"),
                canyon(id = 2, nom = "Alpin"),
            ),
        )
        val viewModel =
            SearchViewModel(
                searchCanyonsUseCase,
                SavedStateHandle(),
                mainDispatcherRule.dispatcher,
                recentCanyonsRepository,
                stayChoice(),
                predictions,
                clock,
                preferences,
            )

        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.scrollResetRequestId)

        viewModel.onQueryChanged("al")
        advanceTimeBy(199)
        assertEquals(0, viewModel.uiState.value.scrollResetRequestId)

        advanceTimeBy(1)
        advanceUntilIdle()
        assertEquals(setOf(1, 2), viewModel.uiState.value.results.map { it.id }.toSet())
        assertEquals(1, viewModel.uiState.value.scrollResetRequestId)

        viewModel.clearQuery()
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.scrollResetRequestId)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `deleting query character resets scroll after distance results are recomputed`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                canyon(id = 1, nom = "Ver proche", latitude = 43.70, longitude = 6.90),
                canyon(id = 2, nom = "Versoud loin", latitude = 44.00, longitude = 7.30),
            ),
        )
        val viewModel =
            SearchViewModel(
                searchCanyonsUseCase,
                SavedStateHandle(),
                mainDispatcherRule.dispatcher,
                recentCanyonsRepository,
                stayChoice(),
                predictions,
                clock,
                preferences,
            )

        advanceTimeBy(250)
        advanceUntilIdle()
        viewModel.onUserLocationUpdated(43.70, 6.90)
        viewModel.onSortSelected(SearchSortField.DISTANCE)
        advanceTimeBy(250)
        advanceUntilIdle()

        viewModel.onQueryChanged("vers")
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(listOf(2), viewModel.uiState.value.results.map { it.id })
        val versScrollResetId = viewModel.uiState.value.scrollResetRequestId

        viewModel.onQueryChanged("ver")
        advanceUntilIdle()

        assertEquals(listOf(1, 2), viewModel.uiState.value.results.map { it.id })
        assertEquals(versScrollResetId + 1, viewModel.uiState.value.scrollResetRequestId)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `location update enables distance sort and the map`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                canyon(id = 1, nom = "Alpha", latitude = 43.70, longitude = 6.90),
                canyon(id = 2, nom = "Beta", latitude = 43.90, longitude = 7.30),
            ),
        )
        val viewModel =
            SearchViewModel(
                searchCanyonsUseCase,
                SavedStateHandle(),
                mainDispatcherRule.dispatcher,
                recentCanyonsRepository,
                stayChoice(),
                predictions,
                clock,
                preferences,
            )

        advanceTimeBy(250)
        advanceUntilIdle()

        viewModel.onLocationPermissionResult(true)
        viewModel.onUserLocationUpdated(43.705, 6.905)
        viewModel.onSortSelected(SearchSortField.DISTANCE)
        viewModel.onResultViewModeChanged(SearchResultViewMode.MAP)
        advanceTimeBy(250)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.hasLocationPermission)
        assertEquals(SearchSortField.DISTANCE, viewModel.uiState.value.criteria.sortField)
        assertEquals(listOf(1, 2), viewModel.uiState.value.results.map { it.id })
        assertEquals(SearchResultViewMode.MAP, viewModel.uiState.value.resultViewMode)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `explorer opens on the list or the map as last left, a stay always on its list`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(canyon(id = 1)))
        preferences.exploreOnMap = true
        fun explorer() = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )

        val first = explorer()
        advanceUntilIdle()
        assertEquals(SearchResultViewMode.MAP, first.uiState.value.resultViewMode)

        first.onResultViewModeChanged(SearchResultViewMode.LIST)
        advanceUntilIdle()
        assertFalse(preferences.exploreOnMap)
        assertEquals(SearchResultViewMode.LIST, explorer().uiState.value.resultViewMode)

        preferences.exploreOnMap = true
        val stay = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(mapOf("stayId" to 3L, "date" to "2026-07-15")),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )
        assertEquals(SearchResultViewMode.LIST, stay.uiState.value.resultViewMode)
        // Changing the view of a stay leaves Explorer's as it was.
        stay.onResultViewModeChanged(SearchResultViewMode.MAP)
        stay.onResultViewModeChanged(SearchResultViewMode.LIST)
        assertTrue(preferences.exploreOnMap)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `to prepare an outing, the favorites come first, on the list, Explorer's view left as it was`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                canyon(id = 1, nom = "riolan", isFavorite = true),
                canyon(id = 2, nom = "aiglun"),
                canyon(id = 3, nom = "bendola", isFavorite = true),
            ),
        )
        preferences.exploreOnMap = true
        val viewModel = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(mapOf("outingPick" to true)),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )
        advanceTimeBy(250)
        advanceUntilIdle()

        assertTrue(viewModel.isOutingPick)
        assertEquals(SearchResultViewMode.LIST, viewModel.uiState.value.resultViewMode)
        assertEquals(listOf(3, 1), viewModel.uiState.value.favorites.map { it.id })
        viewModel.onResultViewModeChanged(SearchResultViewMode.MAP)
        viewModel.onResultViewModeChanged(SearchResultViewMode.LIST)
        assertTrue(preferences.exploreOnMap)

        // A name searched: the results, no longer the favorites apart.
        viewModel.onQueryChanged("riolan")
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), viewModel.uiState.value.favorites.map { it.id })
        assertEquals(listOf(1), viewModel.uiState.value.results.map { it.id })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `without a name nor a filter, the nearest canyons are offered once the position is known`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            (1..8).map { id -> canyon(id = id, nom = "Canyon $id", latitude = 43.0 + id / 10.0, longitude = 7.0) },
        )
        val viewModel = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )
        advanceTimeBy(250)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isResultListDeferred)
        assertEquals(emptyList<Int>(), viewModel.uiState.value.nearby.map { it.id })

        viewModel.onUserLocationUpdated(43.65, 7.0)
        advanceTimeBy(250)
        advanceUntilIdle()

        // Still no list (no name, no filter, no sort by distance): the five nearest come first.
        assertTrue(viewModel.uiState.value.isResultListDeferred)
        assertEquals(listOf(6, 7, 5, 8, 4), viewModel.uiState.value.nearby.map { it.id })

        viewModel.onQueryChanged("canyon 2")
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), viewModel.uiState.value.nearby.map { it.id })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `saved state restores map result view mode`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(canyon(id = 1)))
        val viewModel = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(mapOf("search_result_view_mode" to SearchResultViewMode.MAP.name)),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )

        advanceTimeBy(250)
        advanceUntilIdle()

        assertEquals(SearchResultViewMode.MAP, viewModel.uiState.value.resultViewMode)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `for a day of a stay, the canyons around its place come nearest first, with the drive and the other day planned`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(stayCatalog)
        val outings = FakeOutingRepository()
        val start = LocalDate.of(2026, 7, 16).atTime(9, 0).atZone(zone).toInstant()
        outings.save(
            PlannedOuting(
                1,
                "Riolan",
                start,
                start,
                start,
                choices = OutingChoices(LocalDate.of(2026, 7, 16), LocalTime.of(9, 0)),
                stayId = 3,
            ),
        )
        val drives = FakeDriveTimeRepository().apply { manual[7L to 1] = DriveTime(50, DriveTimeSource.MANUAL) }
        val viewModel = stayViewModel(stayChoice(outings, drives))
        backgroundScope.launch { viewModel.stayPick.collect {} }
        advanceTimeBy(250)
        advanceUntilIdle()

        assertTrue(viewModel.isStayPick)
        val state = viewModel.uiState.value
        // Within 40 km of the campsite, nearest first; the forbidden one cannot be planned.
        assertEquals(listOf(2, 1), state.results.map { it.id })
        assertEquals(SearchSortField.DISTANCE, state.criteria.sortField)
        assertEquals(40, state.criteria.maxDistanceKm)
        val pick = viewModel.stayPick.value!!
        assertEquals(LocalDate.of(2026, 7, 15), pick.date)
        assertEquals("Camping", pick.place.name)
        assertEquals(mapOf(1 to LocalDate.of(2026, 7, 16)), pick.plannedOn)
        assertEquals(DriveTime(50, DriveTimeSource.MANUAL), pick.driveTo(state.results[1]))
        assertEquals(DriveTimeSource.ESTIMATE, pick.driveTo(state.results[0])?.source)

        // Any filter or order of the search, still around the campsite.
        viewModel.onSortSelected(SearchSortField.NAME)
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(listOf(2, 1), viewModel.uiState.value.results.map { it.id })
        // Without the distance filter, still from the campsite.
        viewModel.onSortSelected(SearchSortField.DISTANCE)
        viewModel.onCriteriaChanged(viewModel.uiState.value.criteria.copy(maxDistanceKm = null))
        advanceTimeBy(250)
        advanceUntilIdle()
        assertEquals(listOf(2, 1, 3), viewModel.uiState.value.results.map { it.id })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `for a day of a stay estimated, the canyons get its flow estimate and can be kept to a flow range`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(stayCatalog)
        val day = LocalDate.of(2026, 7, 15)
        every { predictions.observeServerEstimates(any(), day) } returns flowOf(
            mapOf(2 to daily(day, NiveauDebit.CORRECT), 1 to daily(day, NiveauDebit.GROS)),
        )
        val viewModel = stayViewModel(stayChoice())
        backgroundScope.launch { viewModel.estimates.collect {} }
        advanceTimeBy(250)
        advanceUntilIdle()

        val estimates = viewModel.estimates.value!!
        assertEquals(day, estimates.date)
        assertNull(estimates.dayOffset)
        assertEquals(listOf(2, 1), estimates.candidateIds)
        assertEquals(NiveauDebit.CORRECT, estimates.byCanyon.getValue(2).ordinalLevel)
        assertEquals(SearchEstimateDay(day, dayOffset = null, isEstimated = true), viewModel.estimateDay.value)
        assertEquals(listOf(2, 1), viewModel.listed().map { it.id })

        viewModel.onCriteriaChanged(viewModel.uiState.value.criteria.copy(predictedFlowMax = NiveauDebit.CORRECT))
        advanceUntilIdle()
        assertEquals(listOf(2), viewModel.listed().map { it.id })
        assertTrue(viewModel.uiState.value.criteria.hasPredictedFlowFilter)

        viewModel.clearPredictedFlow()
        advanceUntilIdle()
        assertEquals(listOf(2, 1), viewModel.listed().map { it.id })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a flow filter without any estimate lists nothing, once the estimates are read`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(canyon(id = 1, nom = "Alpha")))
        val viewModel = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )
        backgroundScope.launch { viewModel.estimates.collect {} }
        viewModel.onCriteriaChanged(SearchCriteria(predictedFlowMin = NiveauDebit.FILET))
        advanceTimeBy(250)
        advanceUntilIdle()

        // A flow filter alone lists the catalog, whose estimates are read: none here.
        assertEquals(listOf(1), viewModel.uiState.value.results.map { it.id })
        assertNull(viewModel.estimates.value)
        assertFalse(viewModel.estimatesPending.value)
        assertEquals(emptyList<Int>(), viewModel.listed().map { it.id })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a forbidden canyon gets no flow estimate, so never fits a flow range`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns
            flowOf(listOf(canyon(id = 1, nom = "Alpha"), canyon(id = 2, nom = "Beta").copy(isForbidden = true)))
        val today = LocalDate.of(2026, 7, 14)
        every { predictions.observeServerEstimates(listOf(1), today) } returns flowOf(mapOf(1 to daily(today, NiveauDebit.CORRECT)))
        val viewModel = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )
        backgroundScope.launch { viewModel.estimates.collect {} }
        viewModel.onCriteriaChanged(SearchCriteria(predictedFlowMin = NiveauDebit.FILET))
        advanceTimeBy(250)
        advanceUntilIdle()

        assertEquals(setOf(1, 2), viewModel.uiState.value.results.map { it.id }.toSet())
        assertEquals(listOf(1), viewModel.estimates.value!!.candidateIds)
        assertEquals(listOf(1), viewModel.listed().map { it.id })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `before any query or filter, the canyons opened recently get the estimate of the day`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(canyon(id = 1, nom = "Alpha")))
        recentCanyons.value =
            listOf(CanyonSummary(id = 7, nom = "Riolan", pays = "France", cotation = "v4a4III", url = "https://example.test/7"))
        val today = LocalDate.of(2026, 7, 14)
        every { predictions.observeServerEstimates(listOf(7), today) } returns flowOf(mapOf(7 to daily(today, NiveauDebit.GROS)))
        val viewModel = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )
        backgroundScope.launch { viewModel.estimates.collect {} }
        advanceTimeBy(250)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isResultListDeferred)
        val estimates = viewModel.estimates.value!!
        assertEquals(today, estimates.date)
        assertEquals(listOf(7), estimates.candidateIds)
        assertEquals(NiveauDebit.GROS, estimates.byCanyon.getValue(7).ordinalLevel)
    }

    private fun SearchViewModel.listed() = flowFilteredResults(uiState.value.results, uiState.value.criteria, estimates.value)

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the server's estimates cover every result whatever the order, for the day chosen`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(canyon(id = 1, nom = "Alpha"), canyon(id = 2, nom = "Alpine"), canyon(id = 3, nom = "Beta")),
        )
        val today = LocalDate.of(2026, 7, 14)
        val tomorrow = today.plusDays(1)
        every { predictions.observeServerEstimates(any(), today) } returns flowOf(
            mapOf(1 to daily(today, NiveauDebit.CORRECT), 2 to daily(today, NiveauDebit.GROS)),
        )
        every { predictions.observeServerEstimates(any(), tomorrow) } returns flowOf(mapOf(2 to daily(tomorrow, NiveauDebit.CORRECT)))
        val viewModel = SearchViewModel(
            searchCanyonsUseCase,
            SavedStateHandle(),
            mainDispatcherRule.dispatcher,
            recentCanyonsRepository,
            stayChoice(),
            predictions,
            clock,
            preferences,
        )
        backgroundScope.launch { viewModel.estimates.collect {} }
        backgroundScope.launch { viewModel.estimateDay.collect {} }
        advanceTimeBy(250)
        advanceUntilIdle()
        viewModel.onQueryChanged("alp")
        viewModel.onSortSelected(SearchSortField.NAME)
        advanceTimeBy(250)
        advanceUntilIdle()

        val estimates = viewModel.estimates.value!!
        assertEquals(today, estimates.date)
        assertEquals(0, estimates.dayOffset)
        assertEquals(viewModel.uiState.value.results.map { it.id }, estimates.candidateIds)
        assertEquals(setOf(1, 2), estimates.byCanyon.keys)

        viewModel.selectEstimateDay(1)
        viewModel.onCriteriaChanged(
            viewModel.uiState.value.criteria.copy(predictedFlowMin = NiveauDebit.CORRECT, predictedFlowMax = NiveauDebit.CORRECT),
        )
        advanceUntilIdle()
        val later = viewModel.estimates.value!!
        assertEquals(tomorrow, later.date)
        assertEquals(1, later.dayOffset)
        assertEquals(SearchEstimateDay(tomorrow, dayOffset = 1), viewModel.estimateDay.value)
        assertEquals(listOf(2), later.candidateIds)
        assertEquals(listOf(2), viewModel.listed().map { it.id })
    }

    private fun daily(day: LocalDate, level: NiveauDebit): DailyDebitPrediction = estimate(day, level).predictions.single()

    private fun estimate(day: LocalDate, level: NiveauDebit) = CanyonDebitPredictions(
        timezone = "Europe/Paris",
        computedAt = clock.instant(),
        predictions = listOf(
            DailyDebitPrediction(
                date = day,
                horizonDays = 1,
                level = if (level == NiveauDebit.GROS) PredictedDebitLevel.HIGH else PredictedDebitLevel.MEDIUM,
                probabilities = emptyMap(),
                highThreshold = 0.3,
                ordinalLevel = level,
            ),
        ),
    )

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `online, the real drive to the nearest canyons of a stay replaces the estimate`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(stayCatalog)
        coEvery { canyonRepository.getCanyonPreview(any()) } answers {
            val id = firstArg<Int>()
            Result.success(
                CanyonDetail(
                    canyon = Canyon(
                        id = id,
                        nom = "Canyon $id",
                        nomComplet = "Canyon $id",
                        pays = "France",
                        commune = "",
                        cotation = "v3a3II",
                        url = "",
                    ),
                    geoPoints = listOf(GeoPoint(canyonId = id, type = GeoPointType.PARKING_AMONT, latitude = 44.03, longitude = 6.83)),
                ),
            )
        }
        val drives = FakeDriveTimeRepository(route = DriveTime(35, DriveTimeSource.ROUTE, 22.0))
        val viewModel = stayViewModel(stayChoice(drives = drives, online = true))
        backgroundScope.launch { viewModel.stayPick.collect {} }
        advanceTimeBy(250)
        advanceUntilIdle()

        val pick = viewModel.stayPick.value!!
        assertEquals(listOf(35, 35), viewModel.uiState.value.results.map { pick.driveTo(it)?.minutes })
        assertEquals(DriveTimeSource.ROUTE, pick.driveTo(viewModel.uiState.value.results.first())?.source)
    }

    private val zone = ZoneId.of("Europe/Paris")
    private val clock = Clock.fixed(LocalDateTime.of(2026, 7, 14, 10, 0).atZone(zone).toInstant(), zone)

    /** Around the campsite: two canyons near, one forbidden near, one far. */
    private val stayCatalog = listOf(
        canyon(id = 1, nom = "Riolan", latitude = 44.05, longitude = 6.85),
        canyon(id = 2, nom = "Bollinette", latitude = 44.02, longitude = 6.82),
        canyon(id = 3, nom = "Loin", latitude = 46.0, longitude = 7.5),
        canyon(id = 4, nom = "Interdit", latitude = 44.01, longitude = 6.81).copy(isForbidden = true),
    )

    private fun stayViewModel(choice: ChooseStayCanyonUseCase) = SearchViewModel(
        searchCanyonsUseCase,
        SavedStateHandle(mapOf("stayId" to 3L, "date" to "2026-07-15", "outingId" to 0L)),
        mainDispatcherRule.dispatcher,
        recentCanyonsRepository,
        choice,
        predictions,
        clock,
        preferences,
    )

    /** A stay at a campsite from the 14th to the 16th of July. */
    private fun stayChoice(
        outings: FakeOutingRepository = FakeOutingRepository(),
        drives: FakeDriveTimeRepository = FakeDriveTimeRepository(),
        online: Boolean = false,
    ) = ChooseStayCanyonUseCase(
        stayRepository = FakeStayRepository(listOf(Stay(7, LocalDate.of(2026, 7, 14), LocalDate.of(2026, 7, 16), id = 3))),
        placeRepository = FakePlaceRepository(listOf(Place("Camping", 44.0, 6.8, id = 7))),
        outingRepository = outings,
        canyonRepository = canyonRepository,
        driveTimeRepository = drives,
        connectivityObserver = mockk<ConnectivityObserver> { every { isCurrentlyOnline() } returns online },
        clock = clock,
    )

    private fun canyon(
        id: Int,
        nom: String = "Canyon $id",
        pays: String = "France",
        departement: String? = "Ain",
        interet: Float? = 3f,
        isFavorite: Boolean = false,
        latitude: Double? = null,
        longitude: Double? = null,
    ) = CanyonSearchItem(
        id = id,
        nom = nom,
        nomComplet = nom,
        pays = pays,
        countryTokens = pays.split(',').map(String::trim),
        departement = departement,
        departmentTokens = departement?.split(',')?.map(String::trim).orEmpty(),
        cotation = "v3a3III",
        cotationRating = CotationRating.parse("v3a3III"),
        interet = interet,
        isFavorite = isFavorite,
        representativeLat = latitude,
        representativeLng = longitude,
        url = "/canyoning/canyon/$id/test.html",
        searchableText = "$nom $pays ${departement.orEmpty()}".lowercase(),
        normalizedNom = nom.lowercase(),
        normalizedNomComplet = nom.lowercase(),
    )
}

/** A logbook without outings, for the catalog search. */
private fun noOutings(): LogbookRepository = mockk { every { observeDescendedCanyonIds() } returns flowOf(emptySet()) }

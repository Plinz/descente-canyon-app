package fr.descentecanyon.app.ui.map

import androidx.lifecycle.SavedStateHandle
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.MapPosition
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.SearchCriteria
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.FavoritesRepository
import fr.descentecanyon.app.domain.repository.LogbookRepository
import fr.descentecanyon.app.domain.usecase.SearchCanyonsUseCase
import fr.descentecanyon.app.domain.usecase.ToggleFavoriteUseCase
import fr.descentecanyon.app.testutil.FakePreferencesRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MapViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val canyonRepository = mockk<CanyonRepository>()
    private val favoritesRepository = mockk<FavoritesRepository>()
    private val searchCanyonsUseCase = SearchCanyonsUseCase(canyonRepository, noOutings())
    private val toggleFavoriteUseCase = ToggleFavoriteUseCase(favoritesRepository)
    private val preferences = FakePreferencesRepository()
    private val predictions = mockk<DebitPredictionRepository> {
        every { observeServerEstimates(any(), any()) } returns flowOf(emptyMap())
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the cards of the map get the estimate of the list's day, none for a day not estimated`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(catalogItem(id = 1, nom = "riolan"), catalogItem(id = 2, nom = "aiglun")),
        )
        val day = LocalDate.of(2026, 7, 14)
        val estimate = DailyDebitPrediction(
            date = day,
            horizonDays = 0,
            level = PredictedDebitLevel.MEDIUM,
            probabilities = emptyMap(),
            highThreshold = 0.3,
            ordinalLevel = NiveauDebit.CORRECT,
        )
        every { predictions.observeServerEstimates(listOf(1, 2), day) } returns flowOf(mapOf(2 to estimate))
        val viewModel = mapViewModel()
        advanceUntilIdle()
        // No day given yet: no estimate read.
        assertEquals(emptyMap<Int, DailyDebitPrediction>(), viewModel.uiState.value.estimates)

        viewModel.setEstimateDate(day)
        advanceUntilIdle()
        assertEquals(mapOf(2 to estimate), viewModel.uiState.value.estimates)

        viewModel.setEstimateDate(null)
        advanceUntilIdle()
        assertEquals(emptyMap<Int, DailyDebitPrediction>(), viewModel.uiState.value.estimates)
    }

    @Test
    fun `the map opens where it was left at the previous launch`() {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(emptyList())
        preferences.mapPosition = MapPosition(latitude = 43.96, longitude = 7.5, zoom = 11.0)

        val viewModel = mapViewModel()

        assertEquals(MapCameraState(latitude = 43.96, longitude = 7.5, zoom = 11.0), viewModel.uiState.value.cameraState)

        viewModel.onCameraChanged(MapCameraState(latitude = 45.0, longitude = 6.0, zoom = 9.0))
        assertEquals(MapPosition(latitude = 45.0, longitude = 6.0, zoom = 9.0), preferences.mapPosition)
        assertFalse(viewModel.uiState.value.isFirstOpen)
    }

    @Test
    fun `a map never moved opens on the mountains of the catalogue, not on the world`() {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(emptyList())

        val viewModel = mapViewModel()

        assertEquals(FIRST_OPEN_CAMERA, viewModel.uiState.value.cameraState)
        assertTrue(viewModel.uiState.value.isFirstOpen)
        // Not found at the first opening: no message, the map stays there.
        viewModel.onFirstOpenHandled()
        viewModel.onFirstPositionUnavailable()
        assertFalse(viewModel.uiState.value.isFirstOpen)
        assertEquals(null, viewModel.uiState.value.transientMessage)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `permission denial updates ui state`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(emptyList())
        val viewModel = mapViewModel()

        viewModel.onLocationPermissionResult(false)

        assertFalse(viewModel.uiState.value.hasLocationPermission)
        assertTrue(viewModel.uiState.value.hasRequestedLocationPermission)
        assertEquals(null, viewModel.uiState.value.error)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `focus around user stores location and increments request id`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(catalogItem(id = 42)))
        val viewModel = mapViewModel()

        advanceUntilIdle()

        viewModel.focusAroundUser(43.7, 6.9)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(43.7, viewModel.uiState.value.userLatitude)
        assertEquals(6.9, viewModel.uiState.value.userLongitude)
        assertEquals(1, viewModel.uiState.value.focusLocationRequestId)
        assertEquals(listOf(42), viewModel.uiState.value.mapCanyons.map { it.id })
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `select canyon exposes bottom sheet item`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(catalogItem(id = 7, nom = "Aiglun")))
        val viewModel = mapViewModel()

        advanceUntilIdle()
        viewModel.selectCanyon(7)

        assertEquals(7, viewModel.uiState.value.selectedCanyon?.id)
        viewModel.clearSelectedCanyon()
        assertEquals(null, viewModel.uiState.value.selectedCanyon)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `selected canyon favorite can be toggled`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(catalogItem(id = 7)))
        every { favoritesRepository.isFavorite(7) } returns flowOf(false)
        coEvery { favoritesRepository.addFavorite(7) } returns Unit
        val viewModel = mapViewModel()

        advanceUntilIdle()
        viewModel.selectCanyon(7)
        viewModel.toggleSelectedCanyonFavorite()
        advanceUntilIdle()

        coVerify { favoritesRepository.addFavorite(7) }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `saved state restores camera and selected canyon`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(catalogItem(id = 9, nom = "Riou")))
        val savedStateHandle = SavedStateHandle(
            mapOf(
                "map_camera_latitude" to 43.62,
                "map_camera_longitude" to 6.71,
                "map_camera_zoom" to 9.5,
                "map_selected_canyon_id" to 9,
                "map_user_latitude" to 43.61,
                "map_user_longitude" to 6.72,
                "map_focus_location_request_id" to 3,
            ),
        )

        val viewModel = mapViewModel(savedStateHandle)

        advanceUntilIdle()

        assertEquals(43.62, viewModel.uiState.value.cameraState?.latitude)
        assertEquals(6.71, viewModel.uiState.value.cameraState?.longitude)
        assertEquals(9.5, viewModel.uiState.value.cameraState?.zoom)
        assertEquals(9, viewModel.uiState.value.selectedCanyon?.id)
        assertEquals(43.61, viewModel.uiState.value.userLatitude)
        assertEquals(6.72, viewModel.uiState.value.userLongitude)
        assertEquals(3, viewModel.uiState.value.focusLocationRequestId)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `filters update both map markers and result count`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                catalogItem(id = 1, country = "France"),
                catalogItem(id = 2, country = "Espagne"),
            ),
        )
        val viewModel = mapViewModel()

        advanceUntilIdle()
        viewModel.setCriteria(SearchCriteria(selectedCountry = "France"))
        advanceUntilIdle()

        assertEquals(listOf(1), viewModel.uiState.value.mapCanyons.map(CanyonSummary::id))
        assertEquals(1, viewModel.uiState.value.totalResultsCount)
        assertEquals("France", viewModel.uiState.value.criteria.selectedCountry)

        viewModel.setCriteria(SearchCriteria())
        advanceUntilIdle()

        assertEquals(listOf(1, 2), viewModel.uiState.value.mapCanyons.map(CanyonSummary::id))
        assertEquals(2, viewModel.uiState.value.totalResultsCount)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the map shows the canyons of the search, its name included, and none to plan when forbidden`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(
            listOf(
                // Searched by their normalized text, as the catalog keeps it.
                catalogItem(id = 1, nom = "riolan"),
                catalogItem(id = 2, nom = "rioulan").copy(isForbidden = true),
                catalogItem(id = 3, nom = "aiglun"),
            ),
        )
        val viewModel = MapViewModel(
            savedStateHandle = SavedStateHandle(),
            searchCanyonsUseCase = searchCanyonsUseCase,
            favoritesRepository = favoritesRepository.also { every { it.getFavorites() } returns flowOf(emptyList()) },
            toggleFavoriteUseCase = toggleFavoriteUseCase,
            preferencesRepository = preferences,
            debitPredictionRepository = predictions,
        )

        // Nothing is drawn before the search gives its criteria.
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isLoading)

        viewModel.setCriteria(SearchCriteria(query = "rio"))
        advanceUntilIdle()
        assertEquals(setOf(1, 2), viewModel.uiState.value.mapCanyons.map(CanyonSummary::id).toSet())

        viewModel.setCriteria(SearchCriteria(query = "rio"), withoutForbidden = true)
        advanceUntilIdle()
        assertEquals(listOf(1), viewModel.uiState.value.mapCanyons.map(CanyonSummary::id))
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the map knows the search its canyons belong to and the name it last framed`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(catalogItem(id = 1, nom = "riolan")))
        val savedStateHandle = SavedStateHandle()
        val viewModel = mapViewModel(savedStateHandle)
        advanceUntilIdle()
        assertEquals(SearchCriteria(), viewModel.uiState.value.resultsCriteria)

        viewModel.setCriteria(SearchCriteria(query = "rio"))
        advanceUntilIdle()
        assertEquals(SearchCriteria(query = "rio"), viewModel.uiState.value.resultsCriteria)

        viewModel.onSearchFramed("rio")
        // Back on the map after the list, or the screen recreated: the same name is not a new search.
        assertEquals("rio", mapViewModel(savedStateHandle).framedSearchName)
        viewModel.onSearchFramed(null)
        assertEquals(null, viewModel.framedSearchName)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `a position found by the list is shown without moving the map`() = runTest {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(listOf(catalogItem(id = 1)))
        val viewModel = mapViewModel()
        advanceUntilIdle()
        val focus = viewModel.uiState.value.focusLocationRequestId

        viewModel.onKnownUserLocation(43.9, 7.2)

        assertEquals(43.9, viewModel.uiState.value.userLatitude)
        assertEquals(7.2, viewModel.uiState.value.userLongitude)
        assertEquals(focus, viewModel.uiState.value.focusLocationRequestId)
    }

    private fun catalogItem(
        id: Int,
        nom: String = "Riolan",
        country: String = "France",
        latitude: Double = 43.71,
        longitude: Double = 6.88,
    ) = CanyonSearchItem(
        id = id,
        nom = nom,
        nomComplet = nom,
        pays = country,
        countryTokens = listOf(country),
        cotation = "v4a4III",
        cotationRating = CotationRating.parse("v4a4III"),
        url = "/canyoning/canyon/$id/${nom.lowercase()}.html",
        searchableText = nom,
        normalizedNom = nom.lowercase(),
        normalizedNomComplet = nom.lowercase(),
        representativeLat = latitude,
        representativeLng = longitude,
    )

    /** The map as Explorer shows it: with the criteria of its search, none to start with. */
    private fun mapViewModel(savedStateHandle: SavedStateHandle = SavedStateHandle()): MapViewModel {
        every { favoritesRepository.getFavorites() } returns flowOf(emptyList())
        return MapViewModel(
            savedStateHandle = savedStateHandle,
            searchCanyonsUseCase = searchCanyonsUseCase,
            favoritesRepository = favoritesRepository,
            toggleFavoriteUseCase = toggleFavoriteUseCase,
            preferencesRepository = preferences,
            debitPredictionRepository = predictions,
        ).also { it.setCriteria(SearchCriteria()) }
    }
}

/** A logbook without outings, for the catalog search. */
private fun noOutings(): LogbookRepository = mockk { every { observeDescendedCanyonIds() } returns flowOf(emptySet()) }

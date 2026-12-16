package fr.descentecanyon.app.ui.welcome

import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.OnboardingState
import fr.descentecanyon.app.domain.model.ReportZone
import fr.descentecanyon.app.domain.model.normalizeForSearch
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.OnboardingRepository
import fr.descentecanyon.app.testutil.FakePreferencesRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingTourViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val preferences = FakePreferencesRepository()
    private val canyonRepository = mockk<CanyonRepository> {
        every { observeSearchCatalog() } returns flowOf(
            listOf(
                item(1, "France", "Isère", 45.0, 5.0),
                item(2, "France", "Isère", 46.0, 6.0),
                item(3, "France", "Savoie", 47.0, 7.0),
                item(4, "Suisse", "Valais", null, null),
            ),
        )
    }
    private val onboardingRepository = mockk<OnboardingRepository> {
        every { state } returns MutableStateFlow(OnboardingState(isSetUp = true, whatsNewSeen = 3))
    }

    @Test
    fun `the zones of the catalog are offered, with the area already chosen and the news already seen`() = runTest {
        preferences.latestReportsZone = ReportZone(country = "France", department = "Savoie")

        val viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("France" to 3, "Suisse" to 1), state.zones.map { it.name to it.count })
        assertEquals("France" to "Savoie", state.selectedCountry to state.selectedSubdivision)
        assertEquals(3, viewModel.whatsNewSeen)
    }

    @Test
    fun `a chosen area is kept for the reports and the map opens over its canyons`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.selectZone("France", "Isère")
        advanceUntilIdle()

        assertEquals(ReportZone(country = "France", department = "Isère"), preferences.latestReportsZone)
        val position = preferences.mapPosition!!
        assertEquals(45.5, position.latitude, 1e-9)
        assertEquals(5.5, position.longitude, 1e-9)
        assertEquals(8.5, position.zoom, 1e-9)

        viewModel.selectZone("France", null)
        advanceUntilIdle()

        assertEquals(46.0, preferences.mapPosition!!.latitude, 1e-9)
        assertEquals(5.5, preferences.mapPosition!!.zoom, 1e-9)
    }

    @Test
    fun `an area without a located canyon leaves the map where it was`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.selectZone("Suisse", null)
        advanceUntilIdle()

        assertEquals(ReportZone(country = "Suisse"), preferences.latestReportsZone)
        assertNull(preferences.mapPosition)
    }

    @Test
    fun `no area forgets the zone, a subdivision without a country included`() = runTest {
        preferences.latestReportsZone = ReportZone(country = "France")
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.selectZone(null, "Isère")
        advanceUntilIdle()

        assertNull(preferences.latestReportsZone)
        assertNull(viewModel.uiState.value.selectedSubdivision)
    }

    private fun createViewModel() = OnboardingTourViewModel(canyonRepository, preferences, onboardingRepository)

    private fun item(id: Int, pays: String, departement: String, lat: Double?, lng: Double?) = CanyonSearchItem(
        id = id,
        nom = "Canyon $id",
        nomComplet = "Canyon $id",
        pays = pays,
        countryTokens = listOf(pays),
        departement = departement,
        departmentTokens = listOf(departement),
        subdivisionsByCountry = mapOf(pays to listOf(departement)),
        cotation = "V3A3III",
        cotationRating = CotationRating.parse("V3A3III"),
        url = "/canyoning/canyon/$id/test.html",
        searchableText = listOf(pays, departement).joinToString(" ").normalizeForSearch(),
        normalizedNom = "canyon $id",
        normalizedNomComplet = "canyon $id",
        representativeLat = lat,
        representativeLng = lng,
    )
}

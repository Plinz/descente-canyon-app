package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.MapPosition
import fr.descentecanyon.app.domain.model.Place
import fr.descentecanyon.app.testutil.FakePlaceRepository
import fr.descentecanyon.app.testutil.FakePreferencesRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import fr.descentecanyon.app.ui.map.MapCameraState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlacesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val home = Place("Maison", 43.7, 7.26, id = 1)
    private val campsite = Place("Camping du Torrent", 44.08, 7.59, id = 2)

    @Test
    fun `the places are null until loaded, then those of the repository`() = runTest {
        val viewModel = PlacesViewModel(FakePlaceRepository(listOf(home, campsite)), FakePreferencesRepository())
        backgroundScope.launch { viewModel.places.collect {} }

        assertNull(viewModel.places.value)
        advanceUntilIdle()
        assertEquals(listOf(home, campsite), viewModel.places.value)
    }

    @Test
    fun `a saved place joins the list and a saved one that exists is changed`() = runTest {
        val repository = FakePlaceRepository(listOf(home))
        val viewModel = PlacesViewModel(repository, FakePreferencesRepository())
        backgroundScope.launch { viewModel.places.collect {} }
        advanceUntilIdle()

        viewModel.save(Place("Camping du Torrent", 44.08, 7.59))
        advanceUntilIdle()
        assertEquals(listOf("Maison", "Camping du Torrent"), viewModel.places.value?.map { it.name })

        viewModel.save(home.copy(name = "Chez moi"))
        advanceUntilIdle()
        assertEquals(listOf("Camping du Torrent", "Chez moi"), viewModel.places.value?.map { it.name })
        assertEquals(2, viewModel.places.value?.size)
    }

    @Test
    fun `a deleted place leaves the list, the others stay`() = runTest {
        val repository = FakePlaceRepository(listOf(home, campsite))
        val viewModel = PlacesViewModel(repository, FakePreferencesRepository())
        backgroundScope.launch { viewModel.places.collect {} }
        advanceUntilIdle()

        viewModel.delete(home.id)
        advanceUntilIdle()
        assertEquals(listOf(campsite), viewModel.places.value)

        viewModel.delete(campsite.id)
        advanceUntilIdle()
        assertEquals(emptyList<Place>(), viewModel.places.value)
    }

    @Test
    fun `a new place opens the map on the last area seen, else on France`() {
        val unseen = PlacesViewModel(FakePlaceRepository(), FakePreferencesRepository())
        assertEquals(MapCameraState(46.5, 2.5, 5.0), unseen.initialCamera)

        val seen = PlacesViewModel(FakePlaceRepository(), FakePreferencesRepository(mapPosition = MapPosition(44.0, 7.5, 12.0)))
        assertEquals(MapCameraState(44.0, 7.5, 12.0), seen.initialCamera)

        // A wide view is zoomed in enough to pick a place.
        val wide = PlacesViewModel(FakePlaceRepository(), FakePreferencesRepository(mapPosition = MapPosition(44.0, 7.5, 6.0)))
        assertEquals(MapCameraState(44.0, 7.5, PlacesViewModel.PLACE_ZOOM - 2), wide.initialCamera)
    }
}

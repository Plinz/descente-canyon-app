package fr.descentecanyon.app.ui.notifications

import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.FollowedCanyon
import fr.descentecanyon.app.domain.model.FollowedForumCategory
import fr.descentecanyon.app.domain.model.FollowedForumThread
import fr.descentecanyon.app.domain.model.FollowedUser
import fr.descentecanyon.app.domain.model.NotificationCenterState
import fr.descentecanyon.app.domain.model.TrackedActivityEvent
import fr.descentecanyon.app.domain.model.TrackedActivityType
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.NotificationCenterRepository
import fr.descentecanyon.app.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationCenterViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val centerState = MutableStateFlow(NotificationCenterState())
    private val notificationCenterRepository = mockk<NotificationCenterRepository>(relaxUnitFun = true) {
        every { observeState() } returns centerState
    }
    private val canyonRepository = mockk<CanyonRepository>()

    @Test
    fun `the follows and the recent activity are those of the notification center`() = runTest {
        coEvery { canyonRepository.getCanyonSummaries(any()) } returns emptyList()
        val state = NotificationCenterState(
            followedCanyons = listOf(FollowedCanyon(1, "Furon")),
            followedForumCategories = listOf(FollowedForumCategory(key = "16", forumId = 16, forumName = "SUISSE")),
            followedForumThreads = listOf(FollowedForumThread(5, "Sujet", 16, "SUISSE", "https://example.org/t5")),
            followedUsers = listOf(FollowedUser("Max38")),
            recentEvents = listOf(TrackedActivityEvent("e1", TrackedActivityType.DEBIT, "Furon", "Correct", 1L)),
        )
        val viewModel = createViewModel()

        centerState.value = state
        advanceUntilIdle()

        val ui = viewModel.uiState.value
        assertEquals(state.followedCanyons, ui.followedCanyons)
        assertEquals(state.followedForumCategories, ui.followedForumCategories)
        assertEquals(state.followedForumThreads, ui.followedForumThreads)
        assertEquals(state.followedUsers, ui.followedUsers)
        assertEquals(state.recentEvents, ui.recentEvents)
    }

    @Test
    fun `followed canyons get their place, read once, blank ones left out`() = runTest {
        coEvery { canyonRepository.getCanyonSummaries(setOf(1, 2)) } returns
            listOf(summary(1, "Furon", "France", "Isère"), summary(2, "Sans lieu", "", null))
        coEvery { canyonRepository.getCanyonSummaries(setOf(2, 3)) } returns listOf(summary(3, "Gamchi", "Suisse", null))
        centerState.value = NotificationCenterState(followedCanyons = listOf(FollowedCanyon(1, "Furon"), FollowedCanyon(2, "Sans lieu")))
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(mapOf(1 to "Isère · France"), viewModel.uiState.value.canyonPlaces)

        // A third one: only the places not known yet are asked for.
        centerState.value = centerState.value.copy(followedCanyons = centerState.value.followedCanyons + FollowedCanyon(3, "Gamchi"))
        advanceUntilIdle()

        assertEquals(mapOf(1 to "Isère · France", 3 to "Suisse"), viewModel.uiState.value.canyonPlaces)
        coVerify(exactly = 1) { canyonRepository.getCanyonSummaries(setOf(2, 3)) }
    }

    @Test
    fun `places that cannot be read leave the follows shown`() = runTest {
        coEvery { canyonRepository.getCanyonSummaries(any()) } throws IOException("catalog unreadable")
        centerState.value = NotificationCenterState(followedCanyons = listOf(FollowedCanyon(1, "Furon")))

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(listOf(FollowedCanyon(1, "Furon")), viewModel.uiState.value.followedCanyons)
        assertEquals(emptyMap<Int, String>(), viewModel.uiState.value.canyonPlaces)
    }

    @Test
    fun `each removal goes to its own follow list, and the activity can be cleared`() = runTest {
        val viewModel = createViewModel()

        viewModel.removeCanyonFollow(1)
        viewModel.removeForumCategoryFollow("16")
        viewModel.removeForumThreadFollow(5)
        viewModel.removeUserFollow("Max38")
        viewModel.clearRecentActivity()
        advanceUntilIdle()

        coVerify(exactly = 1) {
            notificationCenterRepository.removeCanyonFollow(1)
            notificationCenterRepository.removeForumCategoryFollow("16")
            notificationCenterRepository.removeForumThreadFollow(5)
            notificationCenterRepository.removeUserFollow("Max38")
            notificationCenterRepository.clearRecentActivity()
        }
    }

    private fun createViewModel() = NotificationCenterViewModel(notificationCenterRepository, canyonRepository)

    private fun summary(id: Int, nom: String, pays: String, departement: String?) = CanyonSummary(
        id = id,
        nom = nom,
        pays = pays,
        departement = departement,
        cotation = "V3A3III",
        url = "/canyoning/canyon/$id/test.html",
    )
}

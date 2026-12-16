package fr.descentecanyon.app.ui.home

import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.NiveauDebit
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeFeedNoticesTest {

    @Test
    fun `a passive offline feed tells it is offline, empty or not`() {
        assertEquals(HomeFeedNotice.OFFLINE_BANNER, resolvePassiveNotice(listOf(1), isOnline = false, currentNotice = null))
        assertEquals(HomeFeedNotice.OFFLINE_EMPTY, resolvePassiveNotice(emptyList<Int>(), isOnline = false, currentNotice = null))
    }

    @Test
    fun `back online only the offline notices are cleared`() {
        assertNull(resolvePassiveNotice(listOf(1), isOnline = true, currentNotice = HomeFeedNotice.OFFLINE_BANNER))
        assertNull(resolvePassiveNotice(emptyList<Int>(), isOnline = true, currentNotice = HomeFeedNotice.OFFLINE_EMPTY))
        assertEquals(
            HomeFeedNotice.STALE_BANNER,
            resolvePassiveNotice(listOf(1), isOnline = true, currentNotice = HomeFeedNotice.STALE_BANNER),
        )
    }

    @Test
    fun `a failed refresh keeps its items and says why`() {
        assertEquals(HomeFeedNotice.OFFLINE_BANNER, resolveNotice(listOf(1), isOnline = true, failureKind = HomeFeedFailureKind.NETWORK))
        assertEquals(
            HomeFeedNotice.OFFLINE_EMPTY,
            resolveNotice(emptyList<Int>(), isOnline = true, failureKind = HomeFeedFailureKind.NETWORK),
        )
        assertEquals(HomeFeedNotice.STALE_BANNER, resolveNotice(listOf(1), isOnline = true, failureKind = HomeFeedFailureKind.SERVICE))
        assertEquals(
            HomeFeedNotice.SERVICE_UNAVAILABLE,
            resolveNotice(emptyList<Int>(), isOnline = true, failureKind = HomeFeedFailureKind.SERVICE),
        )
        assertNull(resolveNotice(listOf(1), isOnline = true, failureKind = null))
    }

    @Test
    fun `a failure is a network one when offline or when a network error is behind it`() {
        assertEquals(HomeFeedFailureKind.NETWORK, IllegalStateException("boom").toFailureKind(isOnline = false))
        assertEquals(HomeFeedFailureKind.NETWORK, IOException("wrapped", UnknownHostException()).toFailureKind(isOnline = true))
        assertEquals(HomeFeedFailureKind.NETWORK, RuntimeException(SocketTimeoutException()).toFailureKind(isOnline = true))
        assertEquals(
            HomeFeedFailureKind.NETWORK,
            IOException("Unable to resolve host \"www.descente-canyon.com\"").toFailureKind(isOnline = true),
        )
        assertEquals(HomeFeedFailureKind.SERVICE, IllegalStateException("HTTP 500").toFailureKind(isOnline = true))
    }

    @Test
    fun `a refreshed feed is online with its new items and sync time`() {
        val feed = HomeFeedSectionState(items = listOf(1), isLoading = true, notice = HomeFeedNotice.OFFLINE_BANNER)

        val refreshed = feed.refreshed(listOf(2, 3), syncedAtEpochMs = 99L)

        assertEquals(HomeFeedSectionState(items = listOf(2, 3), isLoading = false, notice = null, lastSyncedAtEpochMs = 99L), refreshed)
    }

    @Test
    fun `a failed or offline feed keeps its items and stops loading`() {
        val feed = HomeFeedSectionState(items = listOf(1), isLoading = true, lastSyncedAtEpochMs = 5L)

        val failed = feed.failed(IllegalStateException("HTTP 500"), isOnline = true)
        val offline = feed.offline()

        assertEquals(HomeFeedSectionState(listOf(1), false, HomeFeedNotice.STALE_BANNER, 5L), failed)
        assertEquals(HomeFeedSectionState(listOf(1), false, HomeFeedNotice.OFFLINE_BANNER, 5L), offline)
    }

    @Test
    fun `connectivity changes only touch the online flag and the notices`() {
        val state = HomeUiState(
            debitFeed = HomeFeedSectionState(items = listOf(debit()), notice = HomeFeedNotice.OFFLINE_BANNER),
            forumFeed = HomeFeedSectionState(notice = HomeFeedNotice.SERVICE_UNAVAILABLE),
        )

        val online = state.withConnectivity(online = true)
        val offline = online.withConnectivity(online = false)

        assertEquals(true, online.isOnline)
        assertNull(online.debitFeed.notice)
        assertEquals(HomeFeedNotice.SERVICE_UNAVAILABLE, online.forumFeed.notice)
        assertEquals(HomeFeedNotice.OFFLINE_BANNER, offline.debitFeed.notice)
        assertEquals(HomeFeedNotice.OFFLINE_EMPTY, offline.forumFeed.notice)
    }

    private fun debit() = Debit(
        canyonId = 1,
        canyonNom = "Furon",
        date = LocalDate.of(2026, 3, 28),
        niveau = NiveauDebit.CORRECT,
        auteur = "Alice",
    )
}

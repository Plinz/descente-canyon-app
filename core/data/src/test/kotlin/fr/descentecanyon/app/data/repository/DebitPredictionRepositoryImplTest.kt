package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.domain.connectivity.ConnectivityObserver
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.FlowRegulation
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.repository.AppServerRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DebitPredictionRepositoryImplTest {

    private val directory: File = Files.createTempDirectory("server-predictions").toFile()
    private val clock = Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneOffset.UTC)
    private val store = ServerPredictionStore(directory, Json { ignoreUnknownKeys = true }, clock).apply {
        install(javaClass.classLoader!!.getResourceAsStream("backend/predictions.json.gz")!!.use { it.readBytes() }, "fixture")
    }
    private val appServer = mockk<AppServerRepository> { coEvery { refreshIfOlderThan(any()) } returns Result.success(Unit) }
    private val modelInfo = mockk<DebitModelInfoStore> {
        coEvery { getReliability(any()) } returns null
        coEvery { getFlowRegulation(any()) } returns null
    }
    private val online = mockk<ConnectivityObserver> { every { isCurrentlyOnline() } returns true }
    private val repository = DebitPredictionRepositoryImpl(modelInfo, store, appServer, online, clock, UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    @Test
    fun `a page whose reports the file knows checks the server at the usual pace`() = runTest {
        // The last report the server knew for 23222 (epoch day 19649): nothing newer on the page.
        val predictions = repository.getPredictions(detail(23222, LocalDate.ofEpochDay(19_649))).getOrThrow()

        assertFalse(predictions.isFromCache)
        assertEquals(LocalDate.of(2026, 11, 25), predictions.predictions.first().date)
        coVerify { appServer.refreshIfOlderThan(DebitPredictionRepositoryImpl.SERVER_CHECK_AFTER) }
    }

    @Test
    fun `the dam or intake known on a canyon comes with its estimate`() = runTest {
        coEvery { modelInfo.getFlowRegulation(23222) } returns FlowRegulation.RELEASES

        assertEquals(FlowRegulation.RELEASES, repository.getPredictions(detail(23222, null)).getOrThrow().flowRegulation)
    }

    @Test
    fun `a report the file does not know yet makes the app check the server again soon`() = runTest {
        repository.getPredictions(detail(23222, LocalDate.of(2026, 11, 24))).getOrThrow()

        coVerify { appServer.refreshIfOlderThan(DebitPredictionRepositoryImpl.BEHIND_CHECK_AFTER) }
    }

    @Test
    fun `a report of today is no input of today's estimate and changes nothing`() = runTest {
        repository.getPredictions(detail(23222, LocalDate.of(2026, 11, 25))).getOrThrow()

        coVerify { appServer.refreshIfOlderThan(DebitPredictionRepositoryImpl.SERVER_CHECK_AFTER) }
        coVerify(exactly = 0) { appServer.refreshIfOlderThan(DebitPredictionRepositoryImpl.BEHIND_CHECK_AFTER) }
    }

    @Test
    fun `a canyon the file lacks or added in the app has no estimate`() = runTest {
        assertTrue(repository.getPredictions(detail(1, null)).isFailure)
        assertTrue(repository.getPredictions(detail(AppCanyons.FIRST_ID, null)).isFailure)
        coVerify(exactly = 1) { appServer.refreshIfOlderThan(any<Duration>()) }
    }

    @Test
    fun `estimates that come after the wait are still told, and given to the lists`() = runTest {
        var updates = 0
        val watching = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { repository.observeUpdates().collect { updates++ } }
        val seen = mutableListOf<Int>()
        val day = LocalDate.of(2026, 11, 25)
        val listing = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.observeServerEstimates(listOf(23222), day).collect { seen += it.size }
        }
        assertEquals(listOf(1), seen)

        store.clear()
        store.installRivers(gzip("""{"schema":1,"gauges":{}}"""), "rivers")

        assertEquals(1, updates)
        assertEquals(listOf(1, 0), seen)
        watching.cancel()
        listing.cancel()
    }

    private fun gzip(text: String): ByteArray = java.io.ByteArrayOutputStream().also { out ->
        java.util.zip.GZIPOutputStream(out).use { it.write(text.toByteArray()) }
    }.toByteArray()

    private fun detail(canyonId: Int, reportDay: LocalDate?) = CanyonDetail(
        canyon = Canyon(
            id = canyonId,
            nom = "Canyon",
            nomComplet = "Canyon",
            pays = "France",
            commune = "",
            cotation = "",
            url = "/c/$canyonId",
        ),
        debits = listOfNotNull(reportDay?.let { Debit(id = 1, canyonId = canyonId, date = it, niveau = NiveauDebit.CORRECT) }),
    )
}

package fr.descentecanyon.app.domain.usecase

import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.isEasierThan
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.DebitPredictionRepository
import fr.descentecanyon.app.domain.repository.DebitRepository
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GetEasierCanyonsUseCaseTest {

    private val canyonRepository = mockk<CanyonRepository>()
    private val predictionRepository = mockk<DebitPredictionRepository>()
    private val debitRepository = mockk<DebitRepository>()
    private val useCase = GetEasierCanyonsUseCase(canyonRepository, predictionRepository, debitRepository)
    private val day = LocalDate.of(2026, 12, 27)

    @Test
    fun `less difficult canyons with a flow estimated correct at most, nearest first`() = runTest {
        given(
            catalog = listOf(
                item(1, 45.0, "v3a4III"),
                item(2, 45.02, "v2a2I"),
                item(3, 45.01, "v3a3III"),
                // Harder in one part, forbidden, not graded, as hard, too far.
                item(4, 45.01, "v4a2II"),
                item(5, 45.01, "v2a2I", forbidden = true),
                item(6, 45.01, ""),
                item(7, 45.01, "v3a4III"),
                item(8, 46.0, "v2a2I"),
                // High, or without an estimate.
                item(9, 45.01, "v2a2II"),
                item(10, 45.01, "v2a2II"),
            ),
            estimates = mapOf(2 to NiveauDebit.CORRECT, 3 to NiveauDebit.FILET, 9 to NiveauDebit.GROS),
            reports = mapOf(2 to Debit(canyonId = 2, date = day.minusDays(3), niveau = NiveauDebit.CORRECT)),
        )

        val easier = useCase(1, day).first()

        assertEquals(listOf(3, 2), easier.map { it.canyon.summary.id })
        assertNull(easier[0].report)
        assertEquals(NiveauDebit.CORRECT, easier[1].report?.niveau)
    }

    @Test
    fun `three canyons at most`() = runTest {
        val around = (2..6).map { item(it, 45.0 + it / 100.0, "v2a2I") }
        given(listOf(item(1, 45.0, "v3a3II")) + around, estimates = around.associate { it.id to NiveauDebit.CORRECT })

        assertEquals(listOf(2, 3, 4), useCase(1, day).first().map { it.canyon.summary.id })
    }

    @Test
    fun `none around a canyon without a grade or unknown`() = runTest {
        given(listOf(item(1, 45.0, ""), item(2, 45.01, "v2a2I")))

        assertTrue(useCase(1, day).first().isEmpty())
        assertTrue(useCase(99, day).first().isEmpty())
    }

    @Test
    fun `easier is never harder in any part of the grade`() {
        assertTrue(rating("v3a3III").isEasierThan(rating("v3a4III")))
        assertFalse(rating("v3a4III").isEasierThan(rating("v3a4III")))
        assertFalse(rating("v1a1IV").isEasierThan(rating("v5a5III")))
        assertFalse(rating("").isEasierThan(rating("v5a5III")))
    }

    private fun given(
        catalog: List<CanyonSearchItem>,
        estimates: Map<Int, NiveauDebit> = emptyMap(),
        reports: Map<Int, Debit> = emptyMap(),
    ) {
        every { canyonRepository.observeSearchCatalog() } returns flowOf(catalog)
        every { predictionRepository.observeServerEstimates(any(), day) } answers {
            flowOf(estimates.filterKeys { it in firstArg<List<Int>>() }.mapValues { (_, level) -> estimate(level) })
        }
        every { debitRepository.observeLatestKnownDebits(any()) } returns flowOf(reports)
    }

    private fun estimate(level: NiveauDebit) = mockk<DailyDebitPrediction> {
        every { isShownWithin(null, NiveauDebit.CORRECT) } returns (level != NiveauDebit.GROS)
    }

    private fun rating(cotation: String) = CotationRating.parse(cotation)

    private fun item(id: Int, latitude: Double, cotation: String, forbidden: Boolean = false) = CanyonSearchItem(
        id = id,
        nom = "Canyon $id",
        nomComplet = "Canyon $id",
        pays = "France",
        cotation = cotation,
        cotationRating = rating(cotation),
        representativeLat = latitude,
        representativeLng = 6.0,
        url = "/canyoning/canyon/$id.html",
        searchableText = "canyon $id",
        normalizedNom = "canyon $id",
        normalizedNomComplet = "canyon $id",
        isForbidden = forbidden,
    )
}

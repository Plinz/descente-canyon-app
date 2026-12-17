package fr.descentecanyon.app.ui.canyon

import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanyonHeroDebitTest {
    @Test
    fun `says nothing on a forbidden canyon`() {
        val detail = detail(isForbidden = true, debits = listOf(report()))

        assertNull(heroDebit(detail, predictions(), isLoadingPredictions = false, isLoadingDebits = false))
    }

    @Test
    fun `takes the estimate of today and the last report with a level`() {
        val debits = listOf(report(id = 2, niveau = NiveauDebit.INCONNU), report(id = 1))

        val shown = heroDebit(detail(debits = debits), predictions(), isLoadingPredictions = false, isLoadingDebits = false)

        assertEquals(0, shown?.estimate?.horizonDays)
        assertEquals(1L, shown?.report?.id)
    }

    @Test
    fun `an estimate of another day is not today's`() {
        val tomorrow = predictions(horizons = listOf(1, 2))

        val shown = heroDebit(detail(debits = listOf(report())), tomorrow, isLoadingPredictions = false, isLoadingDebits = false)

        assertNull(shown?.estimate)
    }

    @Test
    fun `a canyon without position says only its last report`() {
        val detail = detail(isLocated = false, debits = listOf(report()))

        val shown = heroDebit(detail, predictions(), isLoadingPredictions = false, isLoadingDebits = false)

        assertNull(shown?.estimate)
        assertEquals(false, shown?.hasEstimate)
    }

    @Test
    fun `keeps the room of the estimate and of the report while they load`() {
        val shown = heroDebit(detail(), null, isLoadingPredictions = true, isLoadingDebits = true)

        assertTrue(shown?.isLoadingEstimate == true)
        assertTrue(shown?.isLoadingReport == true)
    }

    @Test
    fun `reports loading alone open nothing`() {
        assertNull(heroDebit(detail(isLocated = false), null, isLoadingPredictions = false, isLoadingDebits = true))
    }

    @Test
    fun `says nothing without estimate nor report`() {
        assertNull(heroDebit(detail(), null, isLoadingPredictions = false, isLoadingDebits = false))
    }

    private fun detail(isForbidden: Boolean = false, isLocated: Boolean = true, debits: List<Debit> = emptyList()) = CanyonDetail(
        canyon = Canyon(
            id = 212,
            nom = "Écouges",
            nomComplet = "Écouges",
            pays = "France",
            commune = "Rovon",
            cotation = "v4a3III",
            url = "",
        )
            .copy(isForbidden = isForbidden),
        geoPoints = if (isLocated) {
            listOf(GeoPoint(canyonId = 212, type = GeoPointType.ENTREE, latitude = 45.2, longitude = 5.5))
        } else {
            emptyList()
        },
        debits = debits,
    )

    private fun report(id: Long = 1, niveau: NiveauDebit = NiveauDebit.CORRECT) =
        Debit(id = id, canyonId = 212, date = LocalDate.of(2026, 9, 18), niveau = niveau)

    private fun predictions(horizons: List<Int> = listOf(0, 1, 2)) = CanyonDebitPredictions(
        timezone = "Europe/Paris",
        predictions = horizons.map { horizon ->
            DailyDebitPrediction(
                date = LocalDate.of(2026, 12, 16).plusDays(horizon.toLong()),
                horizonDays = horizon,
                level = PredictedDebitLevel.MEDIUM,
                probabilities = emptyMap(),
                highThreshold = 0.5,
            )
        },
        computedAt = Instant.parse("2026-12-16T06:00:00Z"),
    )
}

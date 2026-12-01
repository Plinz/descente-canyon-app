package fr.descentecanyon.app.domain.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebitPredictionRangeTest {

    @Test
    fun `a confident prediction is shown as a single level`() {
        assertNull(prediction(NiveauDebit.CORRECT, sec = 0.02, filet = 0.15, correct = 0.7, gros = 0.13).likelyRange())
    }

    @Test
    fun `an uncertain prediction gives the predicted level and its most likely neighbour`() {
        assertEquals(
            DebitLevelRange(NiveauDebit.CORRECT, NiveauDebit.GROS),
            prediction(NiveauDebit.CORRECT, filet = 0.1, correct = 0.5, gros = 0.4).likelyRange(),
        )
        assertEquals(
            DebitLevelRange(NiveauDebit.FILET, NiveauDebit.CORRECT),
            prediction(NiveauDebit.CORRECT, filet = 0.45, correct = 0.5, gros = 0.05).likelyRange(),
        )
    }

    @Test
    fun `the extreme levels only have one neighbour`() {
        assertEquals(
            DebitLevelRange(NiveauDebit.SEC, NiveauDebit.FILET),
            prediction(NiveauDebit.SEC, sec = 0.55, filet = 0.45).likelyRange(),
        )
        assertEquals(
            DebitLevelRange(NiveauDebit.TRES_GROS, NiveauDebit.CRUE),
            prediction(NiveauDebit.CRUE, tresGros = 0.42, crue = 0.58).likelyRange(),
        )
    }

    @Test
    fun `a range takes the colour of its higher end`() {
        // "Correct à gros" and "Gros à très gros" share the predicted level GROS: orange and red.
        assertEquals(NiveauDebit.GROS, prediction(NiveauDebit.GROS, correct = 0.4, gros = 0.5, tresGros = 0.1).shownColorLevel())
        assertEquals(NiveauDebit.TRES_GROS, prediction(NiveauDebit.GROS, correct = 0.1, gros = 0.5, tresGros = 0.4).shownColorLevel())
        assertEquals(NiveauDebit.CRUE, prediction(NiveauDebit.TRES_GROS, gros = 0.1, tresGros = 0.5, crue = 0.4).shownColorLevel())
        assertEquals(NiveauDebit.CORRECT, prediction(NiveauDebit.CORRECT, filet = 0.1, correct = 0.8, gros = 0.1).shownColorLevel())
    }

    @Test
    fun `no range without the level distribution`() {
        assertNull(prediction(NiveauDebit.CORRECT).copy(levelProbabilities = emptyMap()).likelyRange())
    }

    @Test
    fun `confidence is the probability of the shown level`() {
        val prediction = prediction(NiveauDebit.SEC, sec = 0.93, filet = 0.06, correct = 0.01)

        assertEquals(0.93, prediction.shownProbability()!!, 1e-9)
        assertEquals(PredictionConfidence.HIGH, prediction.confidence())
    }

    @Test
    fun `a range between two levels can be shown with high confidence`() {
        val prediction = prediction(NiveauDebit.FILET, sec = 0.04, filet = 0.48, correct = 0.45, gros = 0.03)

        assertEquals(0.93, prediction.shownProbability()!!, 1e-9)
        assertEquals(PredictionConfidence.HIGH, prediction.confidence())
    }

    @Test
    fun `confidence drops when the shown answer is less likely`() {
        assertEquals(
            PredictionConfidence.MEDIUM,
            prediction(NiveauDebit.CORRECT, filet = 0.1, correct = 0.75, gros = 0.15).confidence(),
        )
        assertEquals(
            PredictionConfidence.LOW,
            prediction(NiveauDebit.GROS, filet = 0.2, correct = 0.38, gros = 0.22, tresGros = 0.12, crue = 0.08).confidence(),
        )
    }

    @Test
    fun `no confidence without the level distribution`() {
        assertNull(prediction(NiveauDebit.CORRECT).copy(levelProbabilities = emptyMap()).confidence())
    }

    @Test
    fun `a flow filter keeps the level shown within its range`() {
        val correct = prediction(NiveauDebit.CORRECT, filet = 0.15, correct = 0.7, gros = 0.15)
        assertTrue(correct.isShownWithin(NiveauDebit.CORRECT, NiveauDebit.CORRECT))
        assertTrue(correct.isShownWithin(NiveauDebit.FILET, NiveauDebit.GROS))
        assertFalse(correct.isShownWithin(NiveauDebit.GROS, null))
        assertFalse(correct.isShownWithin(null, NiveauDebit.FILET))
        // Either end left open.
        assertTrue(correct.isShownWithin(null, null))
        assertTrue(prediction(NiveauDebit.CRUE, crue = 0.9).isShownWithin(NiveauDebit.TRES_GROS, null))
        assertTrue(prediction(NiveauDebit.SEC, sec = 0.9).isShownWithin(null, NiveauDebit.FILET))
    }

    @Test
    fun `a range shown is kept only when both of its levels are within the filter`() {
        // Shown "Correct à gros".
        val hesitating = prediction(NiveauDebit.CORRECT, filet = 0.1, correct = 0.5, gros = 0.4)
        assertTrue(hesitating.isShownWithin(NiveauDebit.CORRECT, NiveauDebit.GROS))
        assertFalse(hesitating.isShownWithin(NiveauDebit.FILET, NiveauDebit.CORRECT))
        assertFalse(hesitating.isShownWithin(NiveauDebit.GROS, NiveauDebit.CRUE))
    }

    @Test
    fun `a flagged high-flow risk is left out below gros`() {
        // Correct is the most likely, but the risk of a high flow is flagged.
        val risky = prediction(NiveauDebit.CORRECT, correct = 0.7, gros = 0.2, filet = 0.1).copy(level = PredictedDebitLevel.HIGH)
        assertFalse(risky.isShownWithin(NiveauDebit.FILET, NiveauDebit.CORRECT))
        assertTrue(risky.isShownWithin(NiveauDebit.FILET, NiveauDebit.GROS))
        assertTrue(risky.isShownWithin(NiveauDebit.CORRECT, null))
    }

    @Test
    fun `no level estimated, no match`() {
        assertFalse(prediction(NiveauDebit.CORRECT, correct = 0.9).copy(ordinalLevel = null).isShownWithin(null, null))
    }

    private fun prediction(
        level: NiveauDebit,
        sec: Double = 0.0,
        filet: Double = 0.0,
        correct: Double = 0.0,
        gros: Double = 0.0,
        tresGros: Double = 0.0,
        crue: Double = 0.0,
    ) = DailyDebitPrediction(
        date = LocalDate.of(2026, 7, 14),
        horizonDays = 0,
        level = PredictedDebitLevel.MEDIUM,
        probabilities = emptyMap(),
        highThreshold = 0.3,
        ordinalLevel = level,
        levelProbabilities = mapOf(
            NiveauDebit.SEC to sec,
            NiveauDebit.FILET to filet,
            NiveauDebit.CORRECT to correct,
            NiveauDebit.GROS to gros,
            NiveauDebit.TRES_GROS to tresGros,
            NiveauDebit.CRUE to crue,
        ),
    )
}

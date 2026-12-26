package fr.descentecanyon.app.ui.outing

import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.TimeWindow
import java.time.Clock
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutingDayTest {

    private val choices = OutingChoices(date = DAY, anchorTime = LocalTime.of(9, 0))
    private val clock = Clock.fixed(at(8, 0).atZone(PARIS).toInstant(), PARIS)

    @Test
    fun `an outing planned goes from the preparation to the car park, then the descent`() {
        val planned = state(underway = false)
        val underway = state(underway = true)

        assertEquals(OutingMoment.PREPARATION, planned.momentAt(at(8, 59)))
        // At the car park, before it counts as under way.
        assertEquals(OutingMoment.ARRIVAL, planned.momentAt(at(9, 0)))
        // On foot: 20 min of preparation, 30 min of approach.
        assertEquals(OutingMoment.ARRIVAL, underway.momentAt(at(9, 30)))
        val descent = requireNotNull(underway.schedule?.descentStart).estimate
        assertEquals(OutingMoment.ARRIVAL, underway.momentAt(descent.minusMinutes(1)))
        assertEquals(OutingMoment.DESCENT, underway.momentAt(descent))
        assertEquals(OutingMoment.DESCENT, underway.momentAt(at(23, 0)))
    }

    @Test
    fun `an outing not confirmed, or over, is prepared whatever the time`() {
        val notConfirmed = buildOutingState(42, choices, OutingSources(canyon = detail(42), zone = PARIS, isLoading = false), clock)

        assertEquals(OutingMoment.PREPARATION, notConfirmed.momentAt(at(9, 5)))
        assertEquals(OutingMoment.PREPARATION, state(underway = false).momentAt(at(20, 0)))
    }

    @Test
    fun `the hours that bound the day take their place between its moments`() {
        val lines = listOf(
            DayLine.Moment("start", TimeWindow.at(at(9, 55))),
            DayLine.Step("descent", null),
            DayLine.Moment("end", TimeWindow.at(at(13, 25))),
            DayLine.Moment("unknown", null),
        )
        val alert = DayLine.Mark("alert", at(17, 0), DayMark.ALERT)
        val latest = DayLine.Mark("latest", at(11, 27), DayMark.LIMIT)
        val now = DayLine.Mark("now", at(10, 0), DayMark.NOW)
        val early = DayLine.Mark("early", at(9, 0), DayMark.NOW)

        assertEquals(
            listOf(early, lines[0], lines[1], now, latest, lines[2], lines[3], alert),
            lines.withMarks(listOf(alert, latest, now, early)),
        )
    }

    @Test
    fun `a storm sends to no canyon around, nor does the descent`() {
        assertFalse(DecisionDoubt.OTHER_WEATHER.suggestsEasier)
        assertTrue(DecisionDoubt.entries.filter { it.moment == OutingMoment.DESCENT }.none { it.suggestsEasier })
        assertTrue(DecisionDoubt.entries.all { it.sources.isNotBlank() })
        OutingMoment.entries.forEach { moment -> assertTrue(DecisionDoubt.entries.count { it.moment == moment } in 3..4) }
    }

    @Test
    fun `the facts of the plan keep their time`() {
        val computedAt = at(6, 0).atZone(PARIS).toInstant()
        val sources = OutingSources(
            canyon = detail(42),
            zone = PARIS,
            isLoading = false,
            predictions = CanyonDebitPredictions(timezone = "Europe/Paris", predictions = emptyList(), computedAt = computedAt),
        )

        val state = buildOutingState(42, choices, sources, clock)

        assertEquals(computedAt, state.estimateAt)
        assertEquals(null, state.forecastAt)
    }

    private fun state(underway: Boolean): OutingPlanUiState {
        val saved = planned(choices = choices, id = 7)
        return buildOutingState(
            42,
            choices,
            OutingSources(
                canyon = detail(42),
                zone = PARIS,
                isLoading = false,
                saved = saved,
                savedResolved = true,
                underwayId = saved.id.takeIf { underway },
            ),
            clock,
        )
    }

    private fun at(hour: Int, minute: Int): LocalDateTime = DAY.atTime(hour, minute)
}

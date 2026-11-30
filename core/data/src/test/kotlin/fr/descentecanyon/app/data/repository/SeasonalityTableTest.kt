package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.domain.model.DescentSeason
import fr.descentecanyon.app.domain.model.MonthPeriod
import fr.descentecanyon.app.domain.model.NiveauDebit
import java.io.File
import java.time.LocalDate
import java.time.Month
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonalityTableTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `the months give the descents at each flow`() {
        // A month without descents is a bare 0.
        val months = List(12) { index -> if (index == 6) "[0,1,3,1,0,0]" else "0" }
        val payload = """{"version":2,"until":"2026-10-13","levels":["SEC","FILET","CORRECT","GROS","TRES_GROS","CRUE"],
            "canyons":{"7":${months.joinToString(",", "[", "]")}}}"""
        val table = parseSeasonalityTable(json, payload)

        val seasonality = table.seasonality(7)!!
        assertEquals(5, seasonality.descentsByMonth[6])
        assertEquals(5, seasonality.descentCount)
        assertEquals(3, seasonality.profiles[6].levelCounts[NiveauDebit.CORRECT])
        assertEquals(0, seasonality.profiles[0].reportCount)
        assertEquals(Month.JULY, seasonality.profiles[6].month)
        assertEquals(LocalDate.of(2026, 10, 13), seasonality.until)
        assertNull(table.seasonality(9))
    }

    @Test
    fun `the shipped file reads`() {
        val asset = File("../../app/src/main/assets/canyon_seasonality.json")
        assertTrue("missing ${asset.absolutePath}", asset.exists())
        val table = parseSeasonalityTable(json, asset.readText())
        assertTrue(table.canyons.size > 3000)
        // Furon (partie basse): descended from April to October, mostly from May to September; the few
        // descents of winter, correct as nearly all of them, do not make it a season.
        val furon = table.seasonality(27)!!
        assertTrue(furon.hasDescents)
        assertEquals(
            DescentSeason(listOf(MonthPeriod(Month.APRIL, Month.OCTOBER)), busiest = MonthPeriod(Month.MAY, Month.SEPTEMBER)),
            furon.season(),
        )
    }
}

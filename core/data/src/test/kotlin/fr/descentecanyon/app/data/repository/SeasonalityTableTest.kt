package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.domain.model.NiveauDebit
import java.io.File
import java.time.LocalDate
import java.time.Month
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonalityTableTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `own months give the descents and the flows of each month`() {
        val months = List(12) { index -> if (index == 6) listOf(5, 0, 1, 3, 1, 0, 0) else listOf(0, 0, 0, 0, 0, 0, 0) }
        val payload = """{"version":1,"until":"2026-10-13","levels":["SEC","FILET","CORRECT","GROS","TRES_GROS","CRUE"],
            "own":{"7":${months.map { it.joinToString(",", "[", "]") }}},"near":{"8":{"n":4,"s":[0,0,0,100,200,300,200,100,100,0,0,0]}}}"""
        val table = parseSeasonalityTable(json, payload)

        val own = table.seasonality(7)!!
        assertEquals(5, own.descentsByMonth[6])
        assertEquals(5, own.reportCount)
        assertEquals(3, own.profiles[6].levelCounts[NiveauDebit.CORRECT])
        assertEquals(Month.JULY, own.profiles[6].month)
        assertEquals(LocalDate.of(2026, 10, 13), own.until)

        val near = table.seasonality(8)!!
        assertEquals(4, near.neighbourCount)
        assertEquals(0.3, near.neighbourShares!![5], 1e-9)
        assertTrue(near.summary()!!.fromNeighbours)
        assertNull(table.seasonality(9))
    }

    @Test
    fun `the shipped file reads`() {
        val asset = File("../../app/src/main/assets/canyon_seasonality.json")
        assertTrue("missing ${asset.absolutePath}", asset.exists())
        val table = parseSeasonalityTable(json, asset.readText())
        assertTrue(table.own.size > 1000)
        // Lirone (Lombardy) is a summer canyon, busiest in August.
        val lirone = table.seasonality(21000)
        assertNotNull(lirone)
        assertEquals(Month.AUGUST, lirone!!.summary()!!.peakFrom)
    }
}

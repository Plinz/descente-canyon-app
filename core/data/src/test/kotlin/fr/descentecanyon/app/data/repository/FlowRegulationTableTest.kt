package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.domain.model.FlowRegulation
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class FlowRegulationTableTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `every canyon of the shipped list reads back with its kind`() {
        val payload = File("../../modele_statistique/canyon_flow_regulation.json").readText()
        val listed = json.parseToJsonElement(payload).jsonObject.getValue("canyons").jsonObject.size

        val table = flowRegulationTable(json, payload)

        assertEquals(listed, table.size)
        assertEquals(FlowRegulation.RELEASES, table[23208]) // Verdon
        assertEquals(FlowRegulation.EXIT_RELEASES, table[2909]) // Mainmorte, out through the Verdon
        assertEquals(FlowRegulation.REGULATED, table[212]) // Ecouges II, intake at the foot of the C65
    }

    @Test
    fun `an unknown id or kind is skipped`() {
        val table = flowRegulationTable(json, """{"canyons": {"12": "RELEASES", "x": "RELEASES", "13": "LATER"}}""")

        assertEquals(mapOf(12 to FlowRegulation.RELEASES), table)
    }
}

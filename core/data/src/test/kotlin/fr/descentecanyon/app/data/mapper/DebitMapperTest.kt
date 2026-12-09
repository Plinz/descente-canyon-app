package fr.descentecanyon.app.data.mapper

import fr.descentecanyon.app.data.remote.dto.ScrapedDebit
import fr.descentecanyon.app.domain.model.NiveauDebit
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class DebitMapperTest {

    @Test
    fun `ScrapedDebit toDomain keeps canyon name and parses a dated debit`() {
        val scraped = ScrapedDebit(
            canyonId = 220,
            canyonNom = "Ruzand",
            date = "mar. 17/03/2026",
            niveauRaw = "CORRECT",
        )

        val debit = scraped.toDomain()

        assertEquals(220, debit.canyonId)
        assertEquals("Ruzand", debit.canyonNom)
        assertEquals(2026, debit.date.year)
        assertEquals(3, debit.date.monthValue)
        assertEquals(17, debit.date.dayOfMonth)
        assertEquals(NiveauDebit.CORRECT, debit.niveau)
    }
}

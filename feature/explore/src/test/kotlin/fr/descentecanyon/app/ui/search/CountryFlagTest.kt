package fr.descentecanyon.app.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CountryFlagTest {
    @Test
    fun theMainCountriesOfTheCatalogHaveAFlag() {
        assertEquals("🇫🇷", countryFlag("France"))
        assertEquals("🇪🇸", countryFlag("Espagne"))
        assertEquals("🇮🇹", countryFlag("Italie"))
        assertEquals("🇨🇭", countryFlag("Suisse"))
        assertEquals("🇦🇹", countryFlag("Autriche"))
        assertEquals("🇵🇹", countryFlag("Portugal"))
        assertEquals("🇬🇷", countryFlag("Grèce"))
        assertEquals("🇩🇪", countryFlag("Allemagne"))
    }

    @Test
    fun anUnknownNameHasNone() {
        assertNull(countryFlag("Ailleurs"))
    }
}

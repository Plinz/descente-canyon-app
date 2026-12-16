package fr.descentecanyon.app.ui.search

import java.util.Locale

/** The country codes by their French name, the language of the catalog. */
private val countryCodes: Map<String, String> by lazy {
    Locale.getISOCountries().associateBy { code ->
        Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.FRENCH)
    }
}

/** The flag of a country of the catalog, as an emoji; null for a name that is not a country's. */
internal fun countryFlag(name: String): String? = countryCodes[name]?.let { code ->
    code.map { String(Character.toChars(REGIONAL_INDICATOR_A + (it - 'A'))) }.joinToString("")
}

private const val REGIONAL_INDICATOR_A = 0x1F1E6

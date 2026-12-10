package fr.descentecanyon.app.data.mapper

import fr.descentecanyon.app.data.local.catalog.entity.CanyonEntity
import fr.descentecanyon.app.data.local.catalog.entity.SearchIndexEntity
import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.normalizeForSearch
import java.util.Locale

// Search index rows and items, country name normalisation.

/** Localized name of an ISO 3166 region code, or an empty string when the code is not one. */
private fun regionDisplayName(code: String): String = runCatching { Locale.Builder().setRegion(code).build() }
    .getOrNull()
    ?.getDisplayCountry(Locale.getDefault())
    .orEmpty()

internal fun String.normalizeCountryName(): String {
    val normalized = normalizeForSearch()
    if (normalized == "france espagne") {
        return listOf("FR", "ES")
            .map { regionDisplayName(it) }
            .filter { it.isNotBlank() }
            .joinToString(", ") { country ->
                country.replaceFirstChar { char -> if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString() }
            }
            .ifBlank { "France, Espagne" }
    }
    if (length !in 2..3) return trim()

    val code = uppercase()
    return regionDisplayName(code)
        .takeIf { it.isNotBlank() }
        ?.replaceFirstChar { char -> if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString() }
        ?: trim()
}

fun CanyonEntity.toSearchItem(representativeLat: Double? = null, representativeLng: Double? = null): CanyonSearchItem {
    val normalizedCountry = pays.normalizeCountryName()
    val countryTokens = normalizedCountry.toAdministrativeTokens()
    val departmentTokens = departement.toAdministrativeTokens()
    return CanyonSearchItem(
        id = id,
        nom = nom,
        nomComplet = nomComplet,
        pays = normalizedCountry,
        countryTokens = countryTokens,
        region = region,
        departement = departement,
        departmentTokens = departmentTokens,
        commune = commune.takeIf(String::isNotBlank),
        massif = massif,
        bassin = bassin,
        coursEau = coursEau,
        cotation = cotation,
        cotationRating = CotationRating.parse(cotation),
        interet = interet.normalizedInterest(),
        nbVotes = nbVotes,
        altitudeDepart = altitudeDepart,
        denivele = denivele,
        longueur = longueur,
        cascadeMax = cascadeMax,
        cordeMin = cordeMin,
        hasSpecificRegulation = hasSpecificRegulation,
        isForbidden = isForbidden,
        hasNavette = navette.hasUsefulNavette(),
        representativeLat = representativeLat,
        representativeLng = representativeLng,
        url = url,
        searchableText = buildList {
            add(nom)
            add(nomComplet)
            add(normalizedCountry)
            addAll(countryTokens)
            departement?.let(::add)
            addAll(departmentTokens)
            region?.let(::add)
            commune.takeIf(String::isNotBlank)?.let(::add)
            massif?.let(::add)
            bassin?.let(::add)
            coursEau?.let(::add)
        }.joinToString(" ").normalizeForSearch(),
        normalizedNom = nom.normalizeForSearch(),
        normalizedNomComplet = nomComplet.normalizeForSearch(),
    )
}

fun CanyonSearchItem.toSearchIndexEntity(): SearchIndexEntity = SearchIndexEntity(
    id = id,
    nom = nom,
    nomComplet = nomComplet,
    pays = pays,
    countryTokensJson = countryTokens.toJsonString(),
    region = region,
    departement = departement,
    departmentTokensJson = departmentTokens.toJsonString(),
    subdivisionsByCountryJson = subdivisionsByCountry.toJsonString(),
    commune = commune,
    massif = massif,
    bassin = bassin,
    coursEau = coursEau,
    cotation = cotation,
    cotationVertical = cotationRating.vertical,
    cotationAquatic = cotationRating.aquatic,
    cotationEngagement = cotationRating.engagement,
    interet = interet,
    nbVotes = nbVotes,
    altitudeDepart = altitudeDepart,
    denivele = denivele,
    longueur = longueur,
    cascadeMax = cascadeMax,
    cordeMin = cordeMin,
    hasSpecificRegulation = hasSpecificRegulation,
    isForbidden = isForbidden,
    hasNavette = hasNavette,
    representativeLat = representativeLat,
    representativeLng = representativeLng,
    url = url,
    searchableText = searchableText,
    normalizedNom = normalizedNom,
    normalizedNomComplet = normalizedNomComplet,
)

fun SearchIndexEntity.toSearchItem(): CanyonSearchItem = CanyonSearchItem(
    id = id,
    nom = nom,
    nomComplet = nomComplet,
    pays = pays,
    countryTokens = countryTokensJson.fromJsonStringList(),
    region = region,
    departement = departement,
    departmentTokens = departmentTokensJson.fromJsonStringList(),
    subdivisionsByCountry = subdivisionsByCountryJson.fromJsonStringMap(),
    commune = commune,
    massif = massif,
    bassin = bassin,
    coursEau = coursEau,
    cotation = cotation,
    cotationRating = CotationRating(
        raw = cotation,
        vertical = cotationVertical,
        aquatic = cotationAquatic,
        engagement = cotationEngagement,
    ),
    interet = interet,
    nbVotes = nbVotes,
    altitudeDepart = altitudeDepart,
    denivele = denivele,
    longueur = longueur,
    cascadeMax = cascadeMax,
    cordeMin = cordeMin,
    hasSpecificRegulation = hasSpecificRegulation,
    isForbidden = isForbidden,
    hasNavette = hasNavette,
    representativeLat = representativeLat,
    representativeLng = representativeLng,
    url = url,
    searchableText = searchableText,
    normalizedNom = normalizedNom,
    normalizedNomComplet = normalizedNomComplet,
)

private fun String?.hasUsefulNavette(): Boolean {
    val normalized = this?.normalizeForSearch().orEmpty()
    if (normalized.isBlank()) return false
    return normalized !in setOf("non", "no", "aucune", "aucun", "0", "-")
}

private fun String?.toAdministrativeTokens(): List<String> = this.orEmpty()
    .split(',', ';')
    .map(String::trim)
    .filter(String::isNotBlank)
    .distinct()

package fr.descentecanyon.app.ui.home

import fr.descentecanyon.app.domain.model.CanyonSearchItem
import fr.descentecanyon.app.domain.model.CotationRating
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.ForumActiveTopic
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.forumCategoryKey
import fr.descentecanyon.app.domain.model.normalizeForSearch
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePresentationTest {

    private val catalog = listOf(
        item(1, "Furon", "France", "Isère"),
        item(2, "Rio", "France", "Savoie"),
        item(3, "Gamchi", "Suisse", "Valais"),
    )
    private val debits = listOf(debit(1), debit(3), debit(2), debit(1))

    @Test
    fun `without a filter every report shows, up to the limit, and more can be loaded`() {
        val presentation = buildDebitPresentation(debits, catalog, HomeDebitGeoFilterState(), visibleLimit = 3)

        assertEquals(listOf(1, 3, 2), presentation.visibleItems.map { it.canyonId })
        assertEquals(4, presentation.filteredCount)
        assertTrue(presentation.canLoadMore)
    }

    @Test
    fun `a country keeps the reports of its canyons, and the zone list still counts them all`() {
        val filter = HomeDebitGeoFilterState(selectedCountry = "france")

        val presentation = buildDebitPresentation(debits, catalog, filter, visibleLimit = 20)

        assertEquals(listOf(1, 2, 1), presentation.visibleItems.map { it.canyonId })
        assertEquals(3, presentation.filteredCount)
        assertFalse(presentation.canLoadMore)
        // Counted per report: Furon has two.
        assertEquals(listOf("France" to 3, "Suisse" to 1), presentation.countries.map { it.name to it.count })
    }

    @Test
    fun `a subdivision narrows the country further`() {
        val filter = HomeDebitGeoFilterState(selectedCountry = "France", selectedDepartment = "Savoie")

        val presentation = buildDebitPresentation(debits, catalog, filter, visibleLimit = 20)

        assertEquals(listOf(2), presentation.visibleItems.map { it.canyonId })
    }

    @Test
    fun `a negative limit shows nothing`() {
        val presentation = buildDebitPresentation(debits, catalog, HomeDebitGeoFilterState(), visibleLimit = -5)

        assertTrue(presentation.visibleItems.isEmpty())
        assertTrue(presentation.canLoadMore)
    }

    @Test
    fun `the forum presentation filters by forum and counts every forum`() {
        val topics = listOf(topic(1, 16, "SUISSE"), topic(2, 6, "Alpes"), topic(3, 16, "SUISSE"))
        val suisseKey = forumCategoryKey(16, "SUISSE")

        val all = buildForumPresentation(topics, selectedCategoryKey = null)
        val suisse = buildForumPresentation(topics, selectedCategoryKey = suisseKey)

        assertEquals(3, all.visibleTopics.size)
        assertEquals(listOf(1, 3), suisse.visibleTopics.map { it.topicId })
        assertEquals(mapOf(suisseKey to 2, forumCategoryKey(6, "Alpes") to 1), suisse.topicCounts)
        assertEquals(3, suisse.totalTopicCount)
    }

    @Test
    fun `canyon places join department and country without repeating or blanks`() {
        val places = canyonPlacesOf(
            listOf(item(1, "Furon", "France", "Isère"), item(2, "Gamchi", "", "Valais"), item(3, "Pont", "Andorre", "Andorre")),
        )

        assertEquals(mapOf(1 to "Isère, France", 2 to "Valais", 3 to "Andorre"), places)
    }

    private fun debit(canyonId: Int) = Debit(
        canyonId = canyonId,
        canyonNom = "Canyon $canyonId",
        date = LocalDate.of(2026, 3, 28),
        niveau = NiveauDebit.CORRECT,
        auteur = "Alice",
    )

    private fun topic(id: Int, forumId: Int, forumName: String) = ForumActiveTopic(
        topicId = id,
        title = "Sujet $id",
        forumId = forumId,
        forumName = forumName,
        replyCount = 0,
        viewCount = 0,
        lastAuthor = "Max",
        lastPostedAtText = "",
        lastPostedAtEpochMs = 0,
        topicUrl = "https://example.org/t$id",
        lastMessageUrl = "https://example.org/t$id/last",
    )

    private fun item(id: Int, nom: String, pays: String, departement: String) = CanyonSearchItem(
        id = id,
        nom = nom,
        nomComplet = nom,
        pays = pays,
        countryTokens = listOf(pays).filter { it.isNotBlank() },
        departement = departement,
        departmentTokens = listOf(departement),
        subdivisionsByCountry = mapOf(pays to listOf(departement)),
        cotation = "V3A3III",
        cotationRating = CotationRating.parse("V3A3III"),
        url = "/canyoning/canyon/$id/test.html",
        searchableText = listOf(nom, pays, departement).joinToString(" ").normalizeForSearch(),
        normalizedNom = nom.normalizeForSearch(),
        normalizedNomComplet = nom.normalizeForSearch(),
    )
}

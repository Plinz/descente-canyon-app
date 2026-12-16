package fr.descentecanyon.app.data.remote.scraper

import fr.descentecanyon.app.data.mapper.DateParser
import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.AppException
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebitParserTest {

    private fun loadHtml(name: String): String = javaClass.classLoader!!.getResourceAsStream("html/$name")!!
        .bufferedReader().readText()

    @Test
    fun `parse canyon debits returns non-empty list`() {
        val doc = Jsoup.parse(loadHtml("canyon_debits.html"))
        val result = DebitParser.parseCanyonDebits(doc, 2186)
        assertTrue("Expected debits, got empty list", result.isNotEmpty())
    }

    @Test
    fun `canyon debits have correct canyon ID`() {
        val doc = Jsoup.parse(loadHtml("canyon_debits.html"))
        val result = DebitParser.parseCanyonDebits(doc, 2186)
        assertTrue(result.all { it.canyonId == 2186 })
    }

    @Test
    fun `canyon debits have valid niveau`() {
        val validLevels = setOf("CRUE", "TRES_GROS", "GROS", "CORRECT", "FILET", "SEC")
        val doc = Jsoup.parse(loadHtml("canyon_debits.html"))
        val result = DebitParser.parseCanyonDebits(doc, 2186)
        for (debit in result) {
            assertTrue(
                "Invalid niveau: ${debit.niveauRaw}",
                debit.niveauRaw in validLevels,
            )
        }
    }

    @Test
    fun `canyon debits have non-empty date`() {
        val doc = Jsoup.parse(loadHtml("canyon_debits.html"))
        val result = DebitParser.parseCanyonDebits(doc, 2186)
        for (debit in result) {
            assertTrue("Date should not be blank", debit.date.isNotBlank())
        }
    }

    @Test
    fun `canyon debits expose parsable dates`() {
        val doc = Jsoup.parse(loadHtml("canyon_debits.html"))
        val result = DebitParser.parseCanyonDebits(doc, 2186)

        for (debit in result) {
            assertNotNull("Date should be parsable: ${debit.date}", DateParser.parseToLocalDate(debit.date))
        }
    }

    @Test
    fun `merged canyon debit rows are split per author with comments`() {
        val doc = Jsoup.parse(loadHtml("canyon_debits.html"))
        val result = DebitParser.parseCanyonDebits(doc, 2186)
            .filter { it.date == "sam. 19 avril 2025" }

        assertEquals(listOf("ricardcoca", "suze51"), result.mapNotNull { it.auteur })
        assertEquals(2, result.size)
        assertTrue(result.all { !it.commentaire.isNullOrBlank() })
    }

    @Test
    fun `merged canyon debit does not assign a comment to an author without details`() {
        val doc = Jsoup.parse(
            """
            <table id="listedebit"><tbody>
              <tr class="debit4 a2026">
                <td>mer. 19 août 2026</td>
                <td>nec<br />Hodoul</td>
                <td><span title="parcouru"></span></td>
                <td><span class="ic ic-tint"></span></td>
                <td>Douce</td>
                <td>Chaud</td>
                <td><button id="r200716" class="lire">Lire</button></td>
              </tr>
              <tr id="tr200716" class="remarque">
                <td></td>
                <td colspan="6">
                  <div class="userc"><b>Hodoul</b></div>
                  <p>Fait en intégral amont/avale à deux.</p>
                </td>
              </tr>
            </tbody></table>
            """.trimIndent(),
        )

        val result = DebitParser.parseCanyonDebits(doc, 211)

        assertEquals(listOf("nec", "Hodoul"), result.map { it.auteur })
        assertEquals(listOf(null, "Fait en intégral amont/avale à deux."), result.map { it.commentaire })
    }

    @Test
    fun `parse latest debits returns non-empty list`() {
        val doc = Jsoup.parse(loadHtml("derniers_debits.html"))
        val result = DebitParser.parseLatestDebits(doc)
        assertTrue("Expected latest debits, got empty list", result.isNotEmpty())
    }

    @Test
    fun `latest debits have valid canyon IDs`() {
        val doc = Jsoup.parse(loadHtml("derniers_debits.html"))
        val result = DebitParser.parseLatestDebits(doc)
        for (debit in result) {
            assertTrue("Canyon ID should be > 0, got ${debit.canyonId}", debit.canyonId > 0)
        }
    }

    @Test
    fun `latest debits have canyon names`() {
        val doc = Jsoup.parse(loadHtml("derniers_debits.html"))
        val result = DebitParser.parseLatestDebits(doc)
        for (debit in result) {
            assertTrue("Canyon name should not be blank", debit.canyonNom.isNotBlank())
        }
    }

    @Test
    fun `latest debits expose parsable dates`() {
        val doc = Jsoup.parse(loadHtml("derniers_debits.html"))
        val result = DebitParser.parseLatestDebits(doc)

        for (debit in result) {
            assertNotNull("Date should be parsable: ${debit.date}", DateParser.parseToLocalDate(debit.date))
        }
    }

    @Test
    fun `a canyon with thousands of reports is parsed in linear time with the right remarks`() {
        val reports = 4000
        val rows = (1..reports).joinToString("") { index ->
            """<tr class="debit4 a2025"><td>sam. 19 avril 2025</td><td>auteur$index<br />second$index</td>""" +
                """<td><span class="ic ic-ok" title="parcouru"></span></td><td title="Débit correct"></td>""" +
                """<td>Froide</td><td>Bon</td><td><button id="r$index" class="lire btn">Lire</button></td></tr>""" +
                """<tr id="tr$index" style="display:none;" class="remarque"><td></td><td colspan="6">""" +
                """<div class="userc"><b>auteur$index</b></div><p>remarque $index</p></td></tr>"""
        }
        val doc = Jsoup.parse("""<table id="listedebit"><tbody>$rows</tbody></table>""")

        val startedAt = System.nanoTime()
        val result = DebitParser.parseCanyonDebits(doc, 7)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000

        // Looking each remark up in the whole page made this quadratic (an ANR on big canyons).
        assertTrue("Parsing took $elapsedMs ms", elapsedMs < 5_000)
        val last = result.filter { it.auteur == "auteur$reports" }
        assertEquals(listOf("remarque $reports"), last.map { it.commentaire })
        assertTrue(result.any { it.auteur == "second$reports" })
    }

    private fun regularPage(body: String) = Jsoup.parse("""<html><body><ul class="navbar-nav navbar-right"></ul>$body</body></html>""")

    private fun failureOf(block: () -> Unit): AppError? = runCatching(block).exceptionOrNull()?.let { (it as? AppException)?.error }

    @Test
    fun `a maintenance page never passes for a canyon without reports`() {
        val maintenance = Jsoup.parse("<html><body><h1>Maintenance en cours</h1></body></html>")

        assertEquals(AppError.UnexpectedResponse, failureOf { DebitParser.parseCanyonDebitsChecked(maintenance, 7) })
        assertEquals(AppError.UnexpectedResponse, failureOf { DebitParser.parseLatestDebitsChecked(maintenance) })
    }

    @Test
    fun `a regular page without a table is a canyon without reports`() {
        val result = DebitParser.parseCanyonDebitsChecked(regularPage("<p>Aucun débit</p>"), 7)

        assertTrue(result.isEmpty())
    }

    @Test
    fun `the latest debits page without any row means the layout changed`() {
        assertEquals(AppError.SiteFormatChanged, failureOf { DebitParser.parseLatestDebitsChecked(regularPage("<p>x</p>")) })
    }

    @Test
    fun `rows whose dates nothing reads mean the layout changed`() {
        val rows = """<tr class="debit4"><td>le 3 du mois</td><td>Alice</td><td></td><td></td></tr>"""
        val page = regularPage("""<table id="listedebit"><tbody>$rows</tbody></table>""")

        assertEquals(AppError.SiteFormatChanged, failureOf { DebitParser.parseCanyonDebitsChecked(page, 7) })
    }

    @Test
    fun `the real pages pass the checks`() {
        val canyon = Jsoup.parse(loadHtml("canyon_debits.html"))
        val latest = Jsoup.parse(loadHtml("derniers_debits.html"))

        assertTrue(DebitParser.parseCanyonDebitsChecked(canyon, 2186).isNotEmpty())
        assertTrue(DebitParser.parseLatestDebitsChecked(latest).isNotEmpty())
    }
}

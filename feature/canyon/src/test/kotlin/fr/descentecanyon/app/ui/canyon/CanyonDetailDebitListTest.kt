package fr.descentecanyon.app.ui.canyon

import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.NiveauDebit
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanyonDetailDebitListTest {

    private fun report(id: Long, date: String, comment: String? = null) =
        Debit(id = id, canyonId = 212, date = LocalDate.parse(date), niveau = NiveauDebit.CORRECT, commentaire = comment)

    private val reports = listOf(
        report(1, "2026-09-18"),
        report(2, "2026-09-05", "Parking saturé"),
        report(3, "2025-09-30"),
        report(4, "2022-04-12", "Fait avec dérogation"),
        report(5, "2018-04-28", "  "),
    )

    private fun DebitMonths.ids() = months.values.flatten().map { it.id }

    @Test
    fun `reports are grouped by month, newest first`() {
        val list = debitMonths(reports, withComment = false, thisMonth = false, month = Month.APRIL)

        assertEquals(
            listOf(YearMonth.of(2026, 9), YearMonth.of(2025, 9), YearMonth.of(2022, 4), YearMonth.of(2018, 4)),
            list.months.keys.toList(),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), list.ids())
        assertFalse(list.isFiltered)
    }

    @Test
    fun `this month keeps its reports of every year`() {
        val list = debitMonths(reports, withComment = false, thisMonth = true, month = Month.SEPTEMBER)

        assertEquals(listOf(1L, 2L, 3L), list.ids())
        assertTrue(list.thisMonthSelected)
    }

    @Test
    fun `the two filters add up and a blank comment is none`() {
        assertEquals(listOf(2L, 4L), debitMonths(reports, true, false, Month.APRIL).ids())
        assertEquals(listOf(4L), debitMonths(reports, true, true, Month.APRIL).ids())
    }

    @Test
    fun `both filters may leave nothing when each has reports of its own`() {
        val list = debitMonths(listOf(report(1, "2026-09-18"), report(2, "2026-04-05", "Beau")), true, true, Month.SEPTEMBER)

        assertEquals(0, list.size)
        assertTrue(list.offersWithComment && list.offersThisMonth && list.isFiltered)
    }

    @Test
    fun `a filter no report passes is not offered and does not filter`() {
        val list = debitMonths(listOf(report(1, "2026-09-18")), withComment = true, thisMonth = true, month = Month.DECEMBER)

        assertFalse(list.offersWithComment)
        assertFalse(list.offersThisMonth)
        assertFalse(list.isFiltered)
        assertEquals(listOf(1L), list.ids())
    }
}

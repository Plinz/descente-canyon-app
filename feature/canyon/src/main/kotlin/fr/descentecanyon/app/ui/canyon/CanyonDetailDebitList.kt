package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** The flow reports of a canyon under its two filters, one group per month, and the filters worth offering. */
internal data class DebitMonths(
    val months: Map<YearMonth, List<Debit>>,
    val offersWithComment: Boolean,
    val offersThisMonth: Boolean,
    val withCommentSelected: Boolean,
    val thisMonthSelected: Boolean,
) {
    val isFiltered: Boolean get() = withCommentSelected || thisMonthSelected
    val size: Int get() = months.values.sumOf { it.size }
}

/**
 * A filter is offered only when some report passes it: one that empties the list alone is of no use, and a
 * selected one that stops being offered no longer filters. [debits] come newest first and stay so.
 */
internal fun debitMonths(debits: List<Debit>, withComment: Boolean, thisMonth: Boolean, month: Month): DebitMonths {
    val offersWithComment = debits.any { it.hasComment }
    val offersThisMonth = debits.any { it.date.month == month }
    val byComment = withComment && offersWithComment
    val byMonth = thisMonth && offersThisMonth
    val shown = debits.filter { (!byComment || it.hasComment) && (!byMonth || it.date.month == month) }
    return DebitMonths(
        months = shown.groupBy { YearMonth.from(it.date) },
        offersWithComment = offersWithComment,
        offersThisMonth = offersThisMonth,
        withCommentSelected = byComment,
        thisMonthSelected = byMonth,
    )
}

private val Debit.hasComment: Boolean get() = !commentaire.isNullOrBlank()

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DebitFilterChips(
    list: DebitMonths,
    month: Month,
    onWithComment: () -> Unit,
    onThisMonth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (list.offersWithComment) {
            FilterChip(
                selected = list.withCommentSelected,
                onClick = onWithComment,
                label = { Text(stringResource(R.string.debit_filter_with_comment)) },
                modifier = Modifier.testTag(TestTags.DETAIL_DEBIT_FILTER_COMMENT),
            )
        }
        if (list.offersThisMonth) {
            val name = month.getDisplayName(TextStyle.FULL_STANDALONE, LocalLocale.current.platformLocale)
            FilterChip(
                selected = list.thisMonthSelected,
                onClick = onThisMonth,
                label = { Text(stringResource(R.string.debit_filter_this_month, name)) },
                modifier = Modifier.testTag(TestTags.DETAIL_DEBIT_FILTER_MONTH),
            )
        }
    }
}

/** "Septembre 2026", above the reports of the month. It scrolls with them: a sticky one would push the tabs away. */
@Composable
internal fun DebitMonthHeader(month: YearMonth, modifier: Modifier = Modifier) {
    val locale = LocalLocale.current.platformLocale
    Text(
        text = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
            .replaceFirstChar { it.titlecase(locale) },
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

package fr.descentecanyon.app.ui.proposal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonSheet
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.DcSelectField
import fr.descentecanyon.app.ui.design.LocalDcColors

@Composable
internal fun SheetTextField(
    draft: SheetDraft,
    field: SheetField,
    label: Int,
    viewModel: CanyonProposalViewModel,
    error: Boolean = false,
    required: Boolean = false,
    minLines: Int = if (field.isText) 2 else 1,
) {
    val value = draft[field]
    val tooLong = field.isText && value.length > CanyonSheet.MAX_TEXT_LENGTH
    val support = when {
        error -> stringResource(R.string.proposal_required)
        tooLong -> stringResource(R.string.proposal_error_text_too_long)
        else -> null
    }
    OutlinedTextField(
        value = value,
        onValueChange = { viewModel.update(field, it.take(if (field.isText) CanyonSheet.MAX_TEXT_LENGTH + 1 else SHORT_MAX)) },
        label = { Text(stringResource(label) + if (required) " *" else "") },
        isError = error || tooLong,
        supportingText = support?.let { text -> { Text(text) } },
        singleLine = !field.isText,
        minLines = minLines,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun NumberField(draft: SheetDraft, field: SheetField, label: Int, viewModel: CanyonProposalViewModel, modifier: Modifier) {
    val value = draft[field]
    val invalid = value.isNotBlank() && value.trim().toIntOrNull() == null
    OutlinedTextField(
        value = value,
        onValueChange = { viewModel.update(field, it.filter { char -> char.isDigit() }.take(NUMBER_MAX)) },
        label = { Text(stringResource(label)) },
        isError = invalid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
internal fun ShuttleField(draft: SheetDraft, viewModel: CanyonProposalViewModel, modifier: Modifier) {
    val value = draft[SheetField.NAVETTE_KM]
    val invalid = value.isNotBlank() && CanyonSheet.shuttleOf(value).isEmpty()
    OutlinedTextField(
        value = value,
        onValueChange = {
            viewModel.update(SheetField.NAVETTE_KM, it.filter { char -> char.isDigit() || char == '.' || char == ',' }.take(NUMBER_MAX))
        },
        label = { Text(stringResource(R.string.proposal_field_navette)) },
        supportingText = { Text(stringResource(R.string.proposal_field_navette_hint)) },
        isError = invalid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
internal fun DurationField(draft: SheetDraft, field: SheetField, label: Int, viewModel: CanyonProposalViewModel, modifier: Modifier) {
    val value = draft[field]
    OutlinedTextField(
        value = value,
        onValueChange = { viewModel.update(field, it.take(DURATION_MAX)) },
        label = { Text(stringResource(label)) },
        isError = !CanyonSheet.isDuration(value),
        singleLine = true,
        modifier = modifier,
    )
}

@Composable
internal fun CotationFields(draft: SheetDraft, onChange: (Int?, Int?, Int?) -> Unit) {
    Text(stringResource(R.string.proposal_field_cotation), style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CotationPicker(
            label = stringResource(R.string.proposal_cotation_vertical),
            value = draft.vertical?.let { "v$it" },
            options = (1..7).map { it to "v$it" },
            onSelect = { onChange(it, draft.aquatic, draft.engagement) },
            modifier = Modifier.weight(1f),
        )
        CotationPicker(
            label = stringResource(R.string.proposal_cotation_aquatic),
            value = draft.aquatic?.let { "a$it" },
            options = (1..7).map { it to "a$it" },
            onSelect = { onChange(draft.vertical, it, draft.engagement) },
            modifier = Modifier.weight(1f),
        )
        CotationPicker(
            label = stringResource(R.string.proposal_cotation_engagement),
            value = draft.engagement?.let { CanyonSheet.ROMAN[it - 1] },
            options = (1..6).map { it to CanyonSheet.ROMAN[it - 1] },
            onSelect = { onChange(draft.vertical, draft.aquatic, it) },
            modifier = Modifier.weight(1f),
        )
    }
    val partial = listOf(draft.vertical, draft.aquatic, draft.engagement).count { it != null } in 1..2
    if (partial) {
        Text(
            stringResource(R.string.proposal_cotation_partial),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
        )
    }
}

@Composable
private fun CotationPicker(label: String, value: String?, options: List<Pair<Int, String>>, onSelect: (Int?) -> Unit, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        DcSelectField(
            label = label,
            value = value ?: "—",
            onClick = { expanded = true },
            isActive = value != null,
            onClear = { onSelect(null) },
        )
        DcDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (number, text) ->
                DcDropdownMenuItem(text = text, isSelected = text == value, onClick = {
                    expanded = false
                    onSelect(number)
                })
            }
        }
    }
}

private const val SHORT_MAX = 120
private const val NUMBER_MAX = 6
private const val DURATION_MAX = 10

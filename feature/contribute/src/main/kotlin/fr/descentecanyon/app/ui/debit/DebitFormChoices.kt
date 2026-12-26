package fr.descentecanyon.app.ui.debit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes

@Composable
internal fun DebitLevelChoiceSection(
    title: String,
    options: List<FormOption<NiveauDebit>>,
    selected: NiveauDebit?,
    onSelected: (NiveauDebit) -> Unit,
    error: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequiredTitle(title = title, error = error)
        options.chunked(2).forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowOptions.forEach { option ->
                    DebitLevelChoiceCard(
                        option = option,
                        selected = option.value == selected,
                        onClick = { onSelected(option.value) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                if (rowOptions.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DebitLevelChoiceCard(option: FormOption<NiveauDebit>, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    val shapes = LocalDcShapes.current
    val accent = option.indicatorColor ?: MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier
            .heightIn(min = 80.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = shapes.lg,
        color = if (selected) accent.copy(alpha = 0.16f) else colors.surfaceBase,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accent.copy(alpha = 0.72f) else colors.borderSubtle,
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(12.dp),
                    shape = shapes.pill,
                    color = accent,
                    content = {},
                )
                Text(
                    text = option.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            option.description?.let { description ->
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun CompactChoiceChip(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    val shapes = LocalDcShapes.current
    Surface(
        modifier = modifier
            .height(52.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = shapes.pill,
        color = if (selected) colors.primaryAction.copy(alpha = 0.18f) else colors.surfaceBase,
        contentColor = if (selected) colors.primaryAction else colors.textPrimary,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) colors.primaryAction.copy(alpha = 0.7f) else colors.borderSubtle,
        ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal data class FormOption<T>(val value: T, val title: String, val description: String? = null, val indicatorColor: Color? = null)

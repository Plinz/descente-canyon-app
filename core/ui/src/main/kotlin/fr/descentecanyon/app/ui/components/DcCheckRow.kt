package fr.descentecanyon.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.ui.design.LocalDcColors

/**
 * A line with a box, its [title] and an optional [detail]. The whole row is one toggle (state and role
 * announced once by the screen reader), the checkbox itself only draws it.
 */
@Composable
fun DcCheckRow(checked: Boolean, onChange: (Boolean) -> Unit, title: String, modifier: Modifier = Modifier, detail: String? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Column(Modifier.weight(1f).padding(top = 10.dp, bottom = 6.dp, end = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary)
            }
        }
    }
}

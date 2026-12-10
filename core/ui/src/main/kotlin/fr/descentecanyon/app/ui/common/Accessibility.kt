package fr.descentecanyon.app.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics

/**
 * A row that opens and closes a section. Besides the click, it tells the screen reader whether the section is
 * [expanded] and offers the matching action: a bare `clickable` says nothing of the state it toggles.
 */
fun Modifier.expandToggle(expanded: Boolean, onToggle: () -> Unit): Modifier = this
    .clickable(role = Role.Button, onClick = onToggle)
    .semantics {
        if (expanded) {
            collapse {
                onToggle()
                true
            }
        } else {
            expand {
                onToggle()
                true
            }
        }
    }

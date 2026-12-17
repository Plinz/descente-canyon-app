package fr.descentecanyon.app.ui.search

import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

/**
 * Rows of chips and of small buttons close to one another: each takes 40 dp of height instead of the 48 dp
 * Material reserves, which left wide empty bands between them.
 */
@Composable
internal fun CompactTouchTargets(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp, content = content)
}

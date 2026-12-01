package fr.descentecanyon.app.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Where a list of results shows when they change. Left alone, a lazy list keeps its first visible item in place,
 * so the results put before it stay hidden above, as if the list had been scrolled.
 * - Other results asked for ([resetKey] changed: a name, filters, a sort): the list starts at the top.
 * - The same results changing by themselves ([items]: estimates, the position, the catalog): a list at its top
 *   stays there; further down, it keeps the canyon in view.
 * - [alwaysFromTop] (a list out of sight, shown again later): any change of [items] starts at the top.
 *
 * The first composition leaves the list as it was restored (back from a canyon page, after a rotation). Called where
 * the state of the list lives, also while the list itself is not shown, so that a change made meanwhile applies
 * when it comes back. [items] is compared by identity: keep the same instance while the results stay the same.
 */
@Composable
fun LazyListState.ShowResultsFromTop(items: List<*>, resetKey: Any?, alwaysFromTop: Boolean = false) {
    val shown = remember { ShownResults(items, resetKey) }
    // After the composition, before the new items are measured: the position read is where the list was.
    SideEffect {
        val reset = shown.resetKey != resetKey
        val changed = shown.items !== items
        shown.items = items
        shown.resetKey = resetKey
        val atTop = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0
        if (reset || (changed && (alwaysFromTop || atTop))) requestScrollToItem(0)
    }
}

private class ShownResults(var items: List<*>, var resetKey: Any?)

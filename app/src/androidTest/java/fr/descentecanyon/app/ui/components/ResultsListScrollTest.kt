package fr.descentecanyon.app.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * A list of results shows other results from their top, and a list at its top stays there when its results change:
 * left alone, a lazy list keeps its first visible item in place and hides the results put before it.
 */
class ResultsListScrollTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var items by mutableStateOf((0 until 100).toList())
    private var resetKey by mutableIntStateOf(0)
    private var alwaysFromTop by mutableStateOf(false)

    @Test
    fun otherResultsStartAtTheirTop() {
        val state = show()
        scrollTo(state, 40)

        // Filters removed: more results, the canyon at the top of the screen still among them.
        items = (100 until 200) + (0 until 100)
        resetKey++

        assertFirstShown(state, index = 0, key = 100)
    }

    @Test
    fun aListAtItsTopStaysThereWhenItsResultsChange() {
        val state = show()

        // Estimates or the position arriving: results put before the first one shown.
        items = listOf(-3, -2, -1) + items

        assertFirstShown(state, index = 0, key = -3)
    }

    @Test
    fun furtherDownTheCanyonShownStaysInView() {
        val state = show()
        scrollTo(state, 40)

        items = listOf(-3, -2, -1) + items

        assertFirstShown(state, index = 43, key = 40)
    }

    @Test
    fun aListOutOfSightStartsAtItsTopOnAnyChange() {
        alwaysFromTop = true
        val state = show()
        scrollTo(state, 40)

        items = listOf(-3, -2, -1) + items

        assertFirstShown(state, index = 0, key = -3)
    }

    @Test
    fun theListComesBackWhereItWas() {
        // Back from a canyon page: the position restored is kept.
        val state = show(LazyListState(firstVisibleItemIndex = 40))

        assertFirstShown(state, index = 40, key = 40)
    }

    private fun show(state: LazyListState = LazyListState()): LazyListState {
        composeRule.setContent {
            state.ShowResultsFromTop(items = items, resetKey = resetKey, alwaysFromTop = alwaysFromTop)
            LazyColumn(state = state, modifier = Modifier.height(300.dp)) {
                items(items, key = { it }) { item -> Text("Canyon $item", modifier = Modifier.height(50.dp)) }
            }
        }
        composeRule.waitForIdle()
        return state
    }

    private fun scrollTo(state: LazyListState, index: Int) {
        composeRule.runOnIdle { runBlocking { state.scrollToItem(index) } }
        composeRule.waitForIdle()
    }

    private fun assertFirstShown(state: LazyListState, index: Int, key: Int) {
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(index, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
            assertEquals(key, state.layoutInfo.visibleItemsInfo.first().key)
        }
    }
}

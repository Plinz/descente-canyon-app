@file:OptIn(ExperimentalSharedTransitionApi::class)

package fr.descentecanyon.app.ui.design

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.OverlayClip
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The scope of the navigation host in which a canyon card and its page share their bounds. */
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** The scope of the screen being shown or left, set by the screens that take part in the transition. */
val LocalScreenVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

private const val CANYON_TRANSITION_MILLIS = 350

/**
 * The card of a canyon grows into its page, and the page shrinks back into its card. Used by the
 * card ([CanyonSummaryCard][fr.descentecanyon.app.ui.components.CanyonSummaryCard]) and by the
 * root of the page, with the same [canyonId]. A screen outside the host, such as a test or a
 * preview, has no scope and the modifier does nothing.
 */
@Composable
fun Modifier.canyonSharedBounds(canyonId: Int): Modifier {
    val transition = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalScreenVisibilityScope.current ?: return this
    val shape = LocalDcShapes.current.lg
    return with(transition) {
        val state = rememberSharedContentState("canyon-$canyonId")
        // The page and the list have the same background: an outline shows the growing card, only
        // while the two ends are both on screen.
        val outline = if (isTransitionActive && state.isMatchFound) {
            Modifier.border(2.dp, LocalDcColors.current.borderStrong, shape)
        } else {
            Modifier
        }
        this@canyonSharedBounds
            .sharedBounds(
                sharedContentState = state,
                animatedVisibilityScope = visibility,
                boundsTransform = { _, _ -> tween(CANYON_TRANSITION_MILLIS) },
                clipInOverlayDuringTransition = OverlayClip(shape),
            )
            .then(outline)
    }
}

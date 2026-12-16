package fr.descentecanyon.app.ui.welcome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.domain.model.TourPage
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes

/**
 * The picture of a page: the app's own elements in small (its labels, flow badges, map points),
 * so what the page names is recognised on the screens afterwards. Decorative for screen readers.
 */
@Composable
internal fun TourIllustration(page: TourPage, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    val shape = LocalDcShapes.current.lg
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(listOf(colors.waterDeep.copy(alpha = 0.32f), colors.surfaceRaised, colors.rock.copy(alpha = 0.22f))),
            )
            .border(1.dp, colors.borderSubtle, shape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (page != TourPage.WELCOME && page != TourPage.CANYON_MAP) TopoLines(colors.topoLine)
        when (page) {
            TourPage.WELCOME -> GorgePicture()
            TourPage.FIND, TourPage.NEW_EXPLORE -> ExplorePicture()
            TourPage.CANYON_MAP -> CanyonMapPicture()
            TourPage.HOME_FEED -> FeedPicture()
            TourPage.SAFETY -> SafetyPicture()
            TourPage.ZONE -> SymbolPicture(Icons.Default.Place, Icons.Default.MyLocation)
            TourPage.ACCOUNT -> SymbolPicture(Icons.Default.AccountCircle, Icons.Default.WaterDrop)
            TourPage.NEW_NAVIGATION -> NavigationPicture()
            TourPage.NEW_CANYON_PAGE -> CanyonPagePicture()
            TourPage.NEW_OUTINGS -> OutingsPicture()
            TourPage.NEW_ME -> MePicture()
        }
    }
}

/** Contour lines, as on a topographic map. */
@Composable
private fun TopoLines(color: Color) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val stroke = Stroke(width = 1.2.dp.toPx())
        for (index in 0 until 6) {
            val y = size.height * (0.12f + index * 0.16f)
            val path = Path().apply {
                moveTo(-20f, y)
                cubicTo(
                    size.width * 0.3f,
                    y - size.height * 0.12f,
                    size.width * 0.6f,
                    y + size.height * 0.14f,
                    size.width + 20f,
                    y - size.height * 0.04f,
                )
            }
            drawPath(path, color, style = stroke)
        }
    }
}

/** A big symbol with a smaller one at its side (the area and the position, the account). */
@Composable
private fun SymbolPicture(main: ImageVector, badge: ImageVector) {
    val colors = LocalDcColors.current
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.size(104.dp).background(colors.primaryAction.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(main, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(60.dp))
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(38.dp)
                .shadow(3.dp, CircleShape)
                .background(colors.surfaceBase, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(badge, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(24.dp))
        }
    }
}

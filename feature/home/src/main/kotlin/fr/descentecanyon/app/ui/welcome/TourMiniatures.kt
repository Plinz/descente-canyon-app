package fr.descentecanyon.app.ui.welcome

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes

@Composable
internal fun MiniCard(modifier: Modifier = Modifier, widthFraction: Float? = null, content: @Composable () -> Unit) {
    val colors = LocalDcColors.current
    Surface(
        modifier = if (widthFraction != null) modifier.fillMaxWidth(widthFraction) else modifier,
        shape = LocalDcShapes.current.md,
        color = colors.surfaceBase,
        contentColor = colors.textPrimary,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 3.dp,
    ) {
        Column(modifier = Modifier.padding(10.dp)) { content() }
    }
}

/** A two-choice switch as the app's segmented buttons draw it: outlined, the chosen one tinted with a check. */
@Composable
internal fun MiniSegmented(labels: List<String>, selected: Int) {
    val colors = LocalDcColors.current
    val scheme = MaterialTheme.colorScheme
    val shape = LocalDcShapes.current.pill
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(shape)
            .border(1.dp, scheme.outline, shape),
    ) {
        labels.forEachIndexed { index, label ->
            if (index > 0) Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(scheme.outline))
            val chosen = index == selected
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (chosen) scheme.secondaryContainer else Color.Transparent),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (chosen) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = scheme.onSecondaryContainer,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (chosen) scheme.onSecondaryContainer else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = if (chosen) 4.dp else 0.dp),
                )
            }
        }
    }
}

@Composable
internal fun SkeletonBar(widthFraction: Float, height: Dp, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .background(color, RoundedCornerShape(height / 2)),
    )
}

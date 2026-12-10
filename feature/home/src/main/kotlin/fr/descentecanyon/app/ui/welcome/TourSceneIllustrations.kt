package fr.descentecanyon.app.ui.welcome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.map.PointMarker

/** A gorge: two walls, the stream between them, a waterfall falling into its pool. */
@Composable
internal fun GorgePicture() {
    val colors = LocalDcColors.current
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        // The sun rising behind the far wall, which closes the gorge but for a notch of sky.
        drawCircle(colors.rockLight.copy(alpha = 0.7f), radius = h * 0.09f, center = Offset(w * 0.5f, h * 0.13f))
        drawPath(
            polygon(0.34f to 0.16f, 0.44f to 0.12f, 0.5f to 0.15f, 0.57f to 0.1f, 0.66f to 0.14f, 0.66f to 1f, 0.34f to 1f),
            Brush.verticalGradient(listOf(colors.rock.copy(alpha = 0.75f), colors.rock), startY = h * 0.1f, endY = h),
        )
        val left = polygon(
            0f to 0f, 0.36f to 0f, 0.42f to 0.14f, 0.38f to 0.3f, 0.45f to 0.46f, 0.41f to 0.66f, 0.44f to 0.84f, 0.41f to 1f, 0f to 1f,
        )
        val right = polygon(
            1f to 0f, 0.64f to 0f, 0.59f to 0.16f, 0.63f to 0.32f, 0.56f to 0.48f, 0.6f to 0.68f, 0.56f to 0.86f, 0.59f to 1f, 1f to 1f,
        )
        drawPath(left, Brush.horizontalGradient(listOf(colors.rock, colors.rockLight), startX = 0f, endX = w * 0.45f))
        drawPath(right, Brush.horizontalGradient(listOf(colors.rockLight, colors.rock), startX = w * 0.55f, endX = w))
        // Strata, sloping like the rock.
        val strata = 2.dp.toPx()
        listOf(0.2f to 0.26f, 0.38f to 0.18f, 0.58f to 0.3f, 0.78f to 0.22f).forEach { (y, length) ->
            drawLine(
                colors.rock.copy(alpha = 0.55f),
                Offset(w * 0.04f, h * y),
                Offset(w * (0.04f + length), h * (y + 0.04f)),
                strata,
                StrokeCap.Round,
            )
            drawLine(
                colors.rock.copy(alpha = 0.55f),
                Offset(w * (0.96f - length), h * (y + 0.05f)),
                Offset(w * 0.96f, h * (y + 0.01f)),
                strata,
                StrokeCap.Round,
            )
        }
        // The stream above the drop, the fall, then the pool and the stream widening below.
        drawPath(polygon(0.488f to 0.15f, 0.512f to 0.15f, 0.52f to 0.3f, 0.48f to 0.3f), colors.water)
        drawRect(
            Brush.verticalGradient(listOf(colors.snow, colors.waterMist), startY = h * 0.3f, endY = h * 0.58f),
            topLeft = Offset(w * 0.478f, h * 0.3f),
            size = Size(w * 0.044f, h * 0.28f),
        )
        drawPath(
            polygon(0.455f to 0.58f, 0.545f to 0.58f, 0.58f to 0.72f, 0.6f to 1f, 0.4f to 1f, 0.42f to 0.72f),
            Brush.verticalGradient(listOf(colors.water, colors.waterDeep), startY = h * 0.58f, endY = h),
        )
        drawOval(colors.waterMist, Offset(w * 0.43f, h * 0.55f), Size(w * 0.14f, h * 0.07f))
        drawOval(
            colors.snow.copy(alpha = 0.7f),
            Offset(w * 0.44f, h * 0.68f),
            Size(w * 0.12f, h * 0.05f),
            style = Stroke(width = 1.5.dp.toPx()),
        )
    }
}

/** The map of a canyon: its watershed, its stream, a shared track and its points, and the Layers button. */
@Composable
internal fun CanyonMapPicture() {
    val colors = LocalDcColors.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = maxWidth
        val height = maxHeight
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(colors.surfaceBase.copy(alpha = 0.6f))
            val contour = Stroke(width = 1.dp.toPx())
            for (index in 0 until 7) {
                val y = size.height * (0.05f + index * 0.15f)
                val path = Path().apply {
                    moveTo(-10f, y)
                    cubicTo(
                        size.width * 0.25f,
                        y + size.height * 0.1f,
                        size.width * 0.55f,
                        y - size.height * 0.08f,
                        size.width + 10f,
                        y + size.height * 0.05f,
                    )
                }
                drawPath(path, colors.topoLine, style = contour)
            }
            val watershed = polygon(
                0.12f to 0.2f, 0.3f to 0.07f, 0.52f to 0.1f, 0.66f to 0.24f, 0.63f to 0.44f, 0.5f to 0.6f, 0.41f to 0.8f, 0.31f to 0.62f,
                0.15f to 0.5f, 0.08f to 0.34f,
            )
            drawPath(watershed, WatershedFill)
            drawPath(watershed, WatershedLine, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
            val stream = curve(0.28f to 0.2f, 0.34f to 0.42f, 0.41f to 0.8f, 0.47f to 0.99f)
            drawPath(stream, colors.water, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            drawPath(
                curve(0.55f to 0.2f, 0.48f to 0.36f, 0.38f to 0.52f, 0.37f to 0.56f),
                colors.water,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
            val track = curve(0.66f to 0.9f, 0.56f to 0.72f, 0.3f to 0.62f, 0.31f to 0.33f)
            drawPath(
                track,
                TrackColor,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx())),
                ),
            )
        }
        val marker = 24.dp
        listOf(
            GeoPointType.ENTREE to (0.31f to 0.33f),
            GeoPointType.SORTIE to (0.42f to 0.8f),
            GeoPointType.PARKING_AVAL to (0.66f to 0.9f),
        ).forEach { (type, at) ->
            PointMarker(
                type = type,
                size = marker,
                modifier = Modifier.offset(x = width * at.first - marker / 2, y = height * at.second - marker / 2),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp)
                .size(42.dp)
                .shadow(3.dp, CircleShape)
                .background(colors.surfaceBase, CircleShape)
                .border(2.dp, colors.primaryAction, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Layers, contentDescription = null, tint = colors.textPrimary)
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
                .background(colors.surfaceBase.copy(alpha = 0.92f), LocalDcShapes.current.pill)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(modifier = Modifier.size(10.dp).background(WatershedFill.copy(alpha = 0.5f)).border(1.5.dp, WatershedLine))
            Text(
                stringResource(R.string.map_watershed),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
                maxLines = 1,
            )
        }
    }
}

/** A closed shape through [points] given as fractions of the canvas. */
private fun DrawScope.polygon(vararg points: Pair<Float, Float>): Path = Path().apply {
    points.forEachIndexed { index, (x, y) ->
        if (index == 0) moveTo(size.width * x, size.height * y) else lineTo(size.width * x, size.height * y)
    }
    close()
}

/** A smooth line through four points given as fractions of the canvas. */
private fun DrawScope.curve(
    start: Pair<Float, Float>,
    control1: Pair<Float, Float>,
    control2: Pair<Float, Float>,
    end: Pair<Float, Float>,
): Path = Path().apply {
    moveTo(size.width * start.first, size.height * start.second)
    cubicTo(
        size.width * control1.first,
        size.height * control1.second,
        size.width * control2.first,
        size.height * control2.second,
        size.width * end.first,
        size.height * end.second,
    )
}

// The map's watershed colours (MapStyle) and the second track colour (MapTracks), so the picture matches the map.
private val WatershedFill = Color(0x331A6B8A)
private val WatershedLine = Color(0xFF1A6B8A)
private val TrackColor = Color(0xFFE8590C)

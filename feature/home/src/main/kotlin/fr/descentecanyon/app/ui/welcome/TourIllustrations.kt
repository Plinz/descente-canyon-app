package fr.descentecanyon.app.ui.welcome

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.TourPage
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.design.DcFlowBadge
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.map.PointMarker
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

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

/** A gorge: two walls, the stream between them, a waterfall falling into its pool. */
@Composable
private fun GorgePicture() {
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

/** Explorer: the list and the map with the same canyons, each with its estimated flow. */
@Composable
private fun ExplorePicture() {
    val colors = LocalDcColors.current
    MiniCard(widthFraction = 0.86f) {
        MiniSegmented(listOf(stringResource(R.string.explore_mode_list), stringResource(R.string.explore_mode_map)), selected = 0)
        Spacer(modifier = Modifier.height(8.dp))
        MiniCanyonRow(level = NiveauDebit.CORRECT, details = "v3a3 · 4 h")
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.borderSubtle))
        MiniCanyonRow(level = NiveauDebit.FILET, details = "v4a2 · 6 h")
    }
}

@Composable
private fun MiniCanyonRow(level: NiveauDebit, details: String) {
    val colors = LocalDcColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(Brush.verticalGradient(listOf(colors.waterMist, colors.water, colors.rock)), LocalDcShapes.current.sm),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SkeletonBar(widthFraction = 0.8f, height = 9.dp, color = colors.textPrimary.copy(alpha = 0.45f))
            Text(details, style = MaterialTheme.typography.labelSmall, color = colors.textMuted, maxLines = 1)
        }
        DcFlowBadge(niveau = level, label = debitLevelShortLabel(level))
    }
}

/** The map of a canyon: its watershed, its stream, a shared track and its points, and the Layers button. */
@Composable
private fun CanyonMapPicture() {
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

/** The home screen's feed, on the forum. */
@Composable
private fun FeedPicture() {
    val colors = LocalDcColors.current
    MiniCard(widthFraction = 0.86f) {
        MiniSegmented(listOf(stringResource(R.string.home_feed_debits), stringResource(R.string.home_feed_forum)), selected = 1)
        Text(
            stringResource(R.string.home_forum_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
        )
        listOf(0.85f, 0.62f, 0.74f).forEach { fraction ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Default.Forum, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SkeletonBar(widthFraction = fraction, height = 8.dp, color = colors.textPrimary.copy(alpha = 0.42f))
                    SkeletonBar(widthFraction = fraction * 0.5f, height = 6.dp, color = colors.textMuted.copy(alpha = 0.35f))
                }
            }
        }
    }
}

/** The times of an outing, its alert, and SOS. */
@Composable
private fun SafetyPicture() {
    val colors = LocalDcColors.current
    val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalLocale.current.platformLocale)
    val time = { hour: Int, minute: Int -> formatter.format(LocalTime.of(hour, minute)) }
    Row(
        modifier = Modifier.fillMaxWidth(0.88f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MiniCard(modifier = Modifier.weight(1f)) {
            TimelineRow(
                Icons.Default.Hiking,
                stringResource(R.string.outing_departure_label),
                time(9, 0),
                colors.primaryAction,
                last = false,
            )
            TimelineRow(Icons.Default.Home, stringResource(R.string.outing_step_return), time(16, 30), colors.primaryAction, last = false)
            TimelineRow(
                Icons.Default.NotificationsActive,
                stringResource(R.string.outing_alert_time, time(18, 0)),
                null,
                colors.warning,
                last = true,
            )
        }
        Box(
            modifier = Modifier
                .size(64.dp)
                .shadow(4.dp, CircleShape)
                .background(MaterialTheme.colorScheme.error, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("SOS", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun TimelineRow(icon: ImageVector, label: String, value: String?, tint: Color, last: Boolean) {
    val colors = LocalDcColors.current
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            if (!last) Box(modifier = Modifier.width(2.dp).height(12.dp).background(colors.borderStrong.copy(alpha = 0.5f)))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (last) tint else colors.textPrimary,
            fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        value?.let { Text(it, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1) }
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

/** The five tabs, as at the bottom of the app. */
@Composable
private fun NavigationPicture() {
    val colors = LocalDcColors.current
    val tabs = listOf(
        Icons.Default.Home to stringResource(R.string.tab_home),
        Icons.Default.Explore to stringResource(R.string.tab_explore),
        Icons.Default.Hiking to stringResource(R.string.tab_outings),
        Icons.Default.Favorite to stringResource(R.string.tab_favorites),
        Icons.Default.Person to stringResource(R.string.tab_me),
    )
    Column(
        modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight().padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MiniCard(modifier = Modifier.fillMaxWidth()) {
            SkeletonBar(widthFraction = 0.55f, height = 10.dp, color = colors.textPrimary.copy(alpha = 0.42f))
            Spacer(modifier = Modifier.height(6.dp))
            SkeletonBar(widthFraction = 0.85f, height = 7.dp, color = colors.textMuted.copy(alpha = 0.32f))
        }
        Spacer(modifier = Modifier.weight(1f))
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            shape = LocalDcShapes.current.md,
            color = colors.surfaceBase,
            border = BorderStroke(1.dp, colors.borderSubtle),
            shadowElevation = 3.dp,
        ) {
            Row(modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)) {
                tabs.forEachIndexed { index, (icon, label) ->
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(width = 40.dp, height = 24.dp)
                                .background(
                                    if (index ==
                                        0
                                    ) {
                                        colors.primaryAction.copy(alpha = 0.92f)
                                    } else {
                                        Color.Transparent
                                    },
                                    LocalDcShapes.current.pill,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = if (index == 0) colors.primaryActionContent else colors.textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            label,
                            style = TextStyle(fontSize = 10.sp),
                            color = if (index == 0) colors.textPrimary else colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A canyon page: the tabs at the top, the two actions at the bottom. */
@Composable
private fun CanyonPagePicture() {
    val colors = LocalDcColors.current
    val shapes = LocalDcShapes.current
    Surface(
        modifier = Modifier.fillMaxWidth(0.86f).fillMaxHeight().padding(vertical = 12.dp),
        shape = shapes.md,
        color = colors.surfaceBase,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 3.dp,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.9f)
                    .background(Brush.verticalGradient(listOf(colors.waterDeep, colors.rock))),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(colors.surfacePhotoScrim.copy(alpha = 0.72f), shapes.pill)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Map, contentDescription = null, tint = colors.snow, modifier = Modifier.size(12.dp))
                    Text(
                        stringResource(R.string.show_map_points),
                        style = TextStyle(fontSize = 9.sp),
                        color = colors.snow,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                listOf(R.string.tab_topo, R.string.tab_conditions, R.string.tab_photos, R.string.tab_debits).forEachIndexed {
                        index,
                        label,
                    ->
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(label),
                            style = TextStyle(fontSize = 10.sp, fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Normal),
                            color = if (index == 0) colors.primaryAction else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .width(28.dp)
                                .height(2.dp)
                                .background(if (index == 0) colors.primaryAction else Color.Transparent),
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SkeletonBar(widthFraction = 0.9f, height = 6.dp, color = colors.textMuted.copy(alpha = 0.32f))
                SkeletonBar(widthFraction = 0.7f, height = 6.dp, color = colors.textMuted.copy(alpha = 0.32f))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.backgroundElevated)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MiniButton(
                    stringResource(R.string.outing_plan_action),
                    filled = true,
                    icon = Icons.Default.Hiking,
                    modifier = Modifier.weight(1f),
                )
                MiniButton(
                    stringResource(R.string.canyon_action_report_debit),
                    filled = false,
                    icon = Icons.Default.WaterDrop,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MiniButton(label: String, filled: Boolean, icon: ImageVector, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    val shape = LocalDcShapes.current.pill
    Row(
        modifier = modifier
            .background(if (filled) colors.primaryAction else Color.Transparent, shape)
            .border(1.dp, if (filled) colors.primaryAction else colors.borderStrong, shape)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val content = if (filled) colors.primaryActionContent else colors.primaryAction
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(11.dp))
        Text(
            label,
            style = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Medium),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp),
        )
    }
}

/** An outing shared with the team, by a link or a QR code. */
@Composable
private fun OutingsPicture() {
    val colors = LocalDcColors.current
    Row(
        modifier = Modifier.fillMaxWidth(0.88f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MiniCard(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Hiking, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(20.dp))
                SkeletonBar(widthFraction = 0.7f, height = 9.dp, color = colors.textPrimary.copy(alpha = 0.45f))
            }
            Spacer(modifier = Modifier.height(10.dp))
            repeat(3) { index ->
                SkeletonBar(widthFraction = 0.9f - index * 0.18f, height = 6.dp, color = colors.textMuted.copy(alpha = 0.32f))
                Spacer(modifier = Modifier.height(6.dp))
            }
            Row(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .background(colors.primaryAction.copy(alpha = 0.14f), LocalDcShapes.current.pill)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Share, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(14.dp))
            }
        }
        Surface(
            shape = LocalDcShapes.current.sm,
            color = Color.White,
            shadowElevation = 3.dp,
        ) {
            QrPattern(modifier = Modifier.padding(8.dp).size(76.dp))
        }
    }
}

/** A QR code look, drawn: three finder squares and a fixed scatter of modules. */
@Composable
private fun QrPattern(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cells = 21
        val cell = size.minDimension / cells
        val ink = Color(0xFF10212B)
        fun finder(column: Int, row: Int) {
            drawRect(ink, Offset(column * cell, row * cell), Size(cell * 7, cell * 7))
            drawRect(Color.White, Offset((column + 1) * cell, (row + 1) * cell), Size(cell * 5, cell * 5))
            drawRect(ink, Offset((column + 2) * cell, (row + 2) * cell), Size(cell * 3, cell * 3))
        }
        finder(0, 0)
        finder(cells - 7, 0)
        finder(0, cells - 7)
        for (row in 0 until cells) {
            for (column in 0 until cells) {
                val inFinder = (row < 8 && column < 8) || (row < 8 && column >= cells - 8) || (row >= cells - 8 && column < 8)
                if (!inFinder && (row * 7 + column * 13 + row * column) % 5 < 2) {
                    drawRect(ink, Offset(column * cell, row * cell), Size(cell, cell))
                }
            }
        }
    }
}

/** The Moi tab: follows, contributions, a canyon to propose, the idea box, the settings. */
@Composable
private fun MePicture() {
    val colors = LocalDcColors.current
    MiniCard(widthFraction = 0.86f) {
        listOf(
            Icons.Default.NotificationsActive to stringResource(R.string.account_section_follows),
            Icons.Default.WaterDrop to stringResource(R.string.account_section_contributions),
            Icons.Default.AddLocationAlt to stringResource(R.string.proposal_title_new),
            Icons.Default.Lightbulb to stringResource(R.string.feedback_title),
            Icons.Default.Settings to stringResource(R.string.settings_title),
        ).forEach { (icon, label) ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MiniCard(modifier: Modifier = Modifier, widthFraction: Float? = null, content: @Composable () -> Unit) {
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
private fun MiniSegmented(labels: List<String>, selected: Int) {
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
private fun SkeletonBar(widthFraction: Float, height: Dp, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .background(color, RoundedCornerShape(height / 2)),
    )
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

package fr.descentecanyon.app.ui.welcome

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.ui.components.debitLevelShortLabel
import fr.descentecanyon.app.ui.design.DcEstimateBadge
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes

/** Explorer: the list and the map with the same canyons, each with its estimated flow. */
@Composable
internal fun ExplorePicture() {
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
        DcEstimateBadge(niveau = level, label = debitLevelShortLabel(level))
    }
}

/** The home screen's feed, on the forum. */
@Composable
internal fun FeedPicture() {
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

/** The five tabs, as at the bottom of the app. */
@Composable
internal fun NavigationPicture() {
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
internal fun CanyonPagePicture() {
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

/** The Moi tab: follows, contributions, a canyon to propose, the idea box, the settings. */
@Composable
internal fun MePicture() {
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

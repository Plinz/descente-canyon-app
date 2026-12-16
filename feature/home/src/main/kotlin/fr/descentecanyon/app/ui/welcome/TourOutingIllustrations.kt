package fr.descentecanyon.app.ui.welcome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The times of an outing, its alert, and SOS. */
@Composable
internal fun SafetyPicture() {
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

/** An outing shared with the team, by a link or a QR code. */
@Composable
internal fun OutingsPicture() {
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

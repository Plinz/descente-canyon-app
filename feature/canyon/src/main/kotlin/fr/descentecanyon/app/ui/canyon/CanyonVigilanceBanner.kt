package fr.descentecanyon.app.ui.canyon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.VigilancePhenomenon
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.components.color
import fr.descentecanyon.app.ui.components.onColor
import fr.descentecanyon.app.ui.components.rememberNow
import fr.descentecanyon.app.ui.components.vigilanceHours
import fr.descentecanyon.app.ui.components.vigilanceIssuedAt
import fr.descentecanyon.app.ui.components.vigilanceLabel
import fr.descentecanyon.app.ui.test.TestTags
import java.time.Instant

/**
 * Météo-France's vigilance above green, filled with its colour, with the time of the bulletin. Nothing in
 * green nor without a recent bulletin (the user's choice, 2026-12-26).
 */
@Composable
internal fun VigilanceBanner(vigilance: CanyonVigilance, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val now = rememberNow(CanyonVigilance.ZONE).atZone(CanyonVigilance.ZONE).toInstant()
    val warned = vigilance.warnedAt(now) ?: return
    val worst = warned.worst
    val issued = vigilanceIssuedAt(resources, vigilance.bulletin.issuedAt, now)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().testTag(TestTags.DETAIL_VIGILANCE),
        color = worst.level.color,
        contentColor = worst.level.onColor,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(worst.phenomenon.icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(vigilanceLabel(resources, worst), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    vigilanceHours(resources, worst, now).replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.vigilance_source, worst.department, issued),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!warned.isCurrent) {
                    Text(
                        stringResource(R.string.vigilance_older),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}

private val VigilancePhenomenon.icon: ImageVector
    get() = when (this) {
        VigilancePhenomenon.STORM -> Icons.Default.Thunderstorm
        VigilancePhenomenon.RAIN -> Icons.Default.WaterDrop
        VigilancePhenomenon.FLOOD -> Icons.Default.Waves
    }

/** Every warning of the bulletin, today and tomorrow, what the colours mean, and the official pages. */
@Composable
internal fun CanyonVigilanceDetails(vigilance: CanyonVigilance) {
    val bulletin = vigilance.bulletin
    val context = LocalContext.current
    val resources = LocalResources.current
    val now: Instant = rememberNow(CanyonVigilance.ZONE).atZone(CanyonVigilance.ZONE).toInstant()
    val issued = vigilanceIssuedAt(resources, bulletin.issuedAt, now)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(stringResource(R.string.vigilance_sheet_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.vigilance_source, vigilance.departments.joinToString { it.name }, issued),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val toCome = bulletin.warnings.filter { it.until.isAfter(now) }.sortedBy { it.from }
        toCome.forEach { warning ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = MaterialTheme.shapes.small, color = warning.level.color, contentColor = warning.level.onColor) {
                    Icon(warning.phenomenon.icon, contentDescription = null, modifier = Modifier.padding(6.dp).size(20.dp))
                }
                Column {
                    Text(vigilanceLabel(resources, warning), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val hours = vigilanceHours(resources, warning, now)
                    Text(
                        if (vigilance.departments.size > 1) "${warning.department}, $hours" else hours.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        if (!bulletin.isCurrent(now)) {
            Text(stringResource(R.string.vigilance_older), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Text(stringResource(R.string.vigilance_sheet_body), style = MaterialTheme.typography.bodyMedium)
        vigilance.departments.distinctBy { it.officialUrl }.forEach { department ->
            TextButton(onClick = { context.openUrl(department.officialUrl) }) {
                Text(stringResource(R.string.vigilance_sheet_link, department.name))
            }
        }
    }
}

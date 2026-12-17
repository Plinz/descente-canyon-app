package fr.descentecanyon.app.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.ZoneCountry
import fr.descentecanyon.app.ui.design.DcSectionHeader
import fr.descentecanyon.app.ui.design.DcZonePickerSheet
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.LocalDcShapes
import fr.descentecanyon.app.ui.test.TestTags

private const val ZONE_TILES = 8

/** The countries with the most canyons, to start from: a tap opens the area picker on that country. */
@Composable
internal fun SearchZoneTiles(zones: List<ZoneCountry>, onZoneSelected: (String?, String?) -> Unit) {
    // Null: no picker; empty: every zone; else that country only.
    var openOn by rememberSaveable { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier.testTag(TestTags.SEARCH_ZONES),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DcSectionHeader(title = stringResource(R.string.search_zone_choose))
        zones.sortedByDescending { it.count }.take(ZONE_TILES).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { country ->
                    ZoneTile(country, onClick = { openOn = country.name }, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        TextButton(onClick = { openOn = "" }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.zone_filter_all))
        }
    }
    openOn?.let { country ->
        DcZonePickerSheet(
            // A single country opens on its subdivisions.
            zones = zones.filter { country.isEmpty() || it.name == country },
            selectedCountry = null,
            selectedSubdivision = null,
            subtitle = stringResource(R.string.search_zone_filter_hint),
            onZoneSelected = onZoneSelected,
            onDismiss = { openOn = null },
        )
    }
}

@Composable
private fun ZoneTile(country: ZoneCountry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = LocalDcShapes.current.md,
        color = colors.surfaceBase,
        contentColor = colors.textPrimary,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            countryFlag(country.name)?.let { flag ->
                // The name says it already to a screen reader.
                Text(flag, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.clearAndSetSemantics {})
            }
            Column {
                Text(
                    country.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(R.plurals.zone_canyon_count, country.count, country.count),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

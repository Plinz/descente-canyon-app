package fr.descentecanyon.app.ui.debit

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AirTemperature
import fr.descentecanyon.app.domain.model.WaterTemperature
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.design.excludeFromBackGesture
import fr.descentecanyon.app.ui.test.TestTags
import kotlin.math.roundToInt

/** The two temperatures of a report, from cold to hot: a finger slid along each, nothing to open. Optional. */
@Composable
internal fun TemperatureScales(
    water: WaterTemperature?,
    air: AirTemperature?,
    onWaterChanged: (WaterTemperature) -> Unit,
    onAirChanged: (AirTemperature) -> Unit,
) {
    // "I do not know" is the same as nothing chosen: the report says so either way.
    val waterIndex = WATER_SCALE.indexOfFirst { it.value == water }.takeIf { it >= 0 }
    val airIndex = AIR_SCALE.indexOfFirst { it.value == air }.takeIf { it >= 0 }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TemperaturesTitle()
        val waterSteps = WATER_SCALE.map { stringResource(it.label) }
        val airSteps = AIR_SCALE.map { stringResource(it.label) }
        val setWater = { index: Int? -> onWaterChanged(index?.let { WATER_SCALE[it].value } ?: WaterTemperature.INCONNUE) }
        val setAir = { index: Int? -> onAirChanged(index?.let { AIR_SCALE[it].value } ?: AirTemperature.INCONNUE) }
        val waterLabel = stringResource(R.string.debit_temperature_water_label)
        val airLabel = stringResource(R.string.debit_temperature_air_label)
        BandScale(waterLabel, waterSteps, waterIndex, setWater, Modifier.testTag(TestTags.DEBIT_WATER_SCALE))
        BandScale(airLabel, airSteps, airIndex, setAir, Modifier.testTag(TestTags.DEBIT_AIR_SCALE))
    }
}

/** The step chosen in words, null without an answer. */
@Composable
internal fun waterTemperatureLabel(value: WaterTemperature?): String? =
    WATER_SCALE.firstOrNull { it.value == value }?.let { stringResource(it.label) }

@Composable
internal fun airTemperatureLabel(value: AirTemperature?): String? =
    AIR_SCALE.firstOrNull { it.value == value }?.let { stringResource(it.label) }

/** What each step means is one touch away, for whoever hesitates between two. */
@Composable
private fun TemperaturesTitle() {
    var showInfo by remember { mutableStateOf(false) }
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(stringResource(R.string.debit_temperatures_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.debit_temperature_water_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    WATER_SCALE.forEach { TemperatureMeaning(it.label, it.meaning) }
                    Text(
                        stringResource(R.string.debit_temperature_air_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    AIR_SCALE.forEach { TemperatureMeaning(it.label, it.meaning) }
                }
            },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text(stringResource(R.string.close)) } },
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.debit_temperatures_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.debit_choice_info),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable(role = Role.Button) { showInfo = true }.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun TemperatureMeaning(@StringRes label: Int, @StringRes meaning: Int) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(meaning), style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary)
    }
}

/**
 * Five coloured steps under the finger: slide or touch, the step under it is chosen; touching the
 * chosen one again removes the answer.
 */
@Composable
private fun BandScale(label: String, steps: List<String>, selected: Int?, onSelected: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDcColors.current
    val current by rememberUpdatedState(selected)
    val change by rememberUpdatedState(onSelected)
    val none = stringResource(R.string.debit_temperature_none)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(36.dp))
        Row(
            modifier = modifier
                .weight(1f)
                .height(48.dp)
                .excludeFromBackGesture()
                .clip(RoundedCornerShape(14.dp))
                .border(BorderStroke(1.dp, colors.borderSubtle), RoundedCornerShape(14.dp))
                .pointerInput(steps.size) {
                    fun stepAt(x: Float) = (x / size.width * steps.size).toInt().coerceIn(0, steps.lastIndex)
                    detectHorizontalDragGestures(
                        onDragStart = { change(stepAt(it.x)) },
                        onHorizontalDrag = { pointer, _ -> stepAt(pointer.position.x).let { if (it != current) change(it) } },
                    )
                }
                .pointerInput(steps.size) {
                    detectTapGestures { at ->
                        val step = (at.x / size.width * steps.size).toInt().coerceIn(0, steps.lastIndex)
                        change(step.takeIf { it != current })
                    }
                }
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = selected?.let(steps::get) ?: none
                    progressBarRangeInfo = ProgressBarRangeInfo((selected ?: 0).toFloat(), 0f..steps.lastIndex.toFloat(), steps.size - 2)
                    setProgress { value ->
                        change(value.roundToInt().coerceIn(0, steps.lastIndex))
                        true
                    }
                },
        ) {
            steps.forEachIndexed { index, step ->
                val isSelected = index == selected
                val color = SCALE_COLORS[index]
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight().background(if (isSelected) color else color.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = step,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        textAlign = TextAlign.Center,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Color.White else colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }
        }
    }
}

private class TemperatureStep<T>(val value: T, @param:StringRes val label: Int, @param:StringRes val meaning: Int)

/** Cold to hot; white is read on each (4.5:1 or more). */
private val SCALE_COLORS = listOf(Color(0xFF1F4E9E), Color(0xFF1B6FA8), Color(0xFF1C7A72), Color(0xFFB04A00), Color(0xFFB3261E))

private val WATER_SCALE = listOf(
    TemperatureStep(WaterTemperature.GLACEE, R.string.debit_water_glacee, R.string.debit_water_glacee_description),
    TemperatureStep(WaterTemperature.TRES_FROIDE, R.string.debit_water_tres_froide, R.string.debit_water_tres_froide_description),
    TemperatureStep(WaterTemperature.FROIDE, R.string.debit_water_froide, R.string.debit_water_froide_description),
    TemperatureStep(WaterTemperature.DOUCE, R.string.debit_water_douce, R.string.debit_water_douce_description),
    TemperatureStep(WaterTemperature.CHAUDE, R.string.debit_water_chaude, R.string.debit_water_chaude_description),
)

private val AIR_SCALE = listOf(
    TemperatureStep(AirTemperature.FROID, R.string.debit_air_froid, R.string.debit_air_froid_description),
    TemperatureStep(AirTemperature.FRISQUET, R.string.debit_air_frisquet, R.string.debit_air_frisquet_description),
    TemperatureStep(AirTemperature.BON, R.string.debit_air_bon, R.string.debit_air_bon_description),
    TemperatureStep(AirTemperature.CHAUD, R.string.debit_air_chaud, R.string.debit_air_chaud_description),
    TemperatureStep(AirTemperature.SUPER_CHAUD, R.string.debit_air_super_chaud, R.string.debit_air_super_chaud_description),
)

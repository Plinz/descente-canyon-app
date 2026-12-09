package fr.descentecanyon.app.ui.outing

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.DriveTime
import fr.descentecanyon.app.domain.model.DriveTimeSource
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingSettings
import fr.descentecanyon.app.domain.model.SeasonCheck
import fr.descentecanyon.app.domain.model.TimeWindow
import fr.descentecanyon.app.domain.model.WeatherCondition
import fr.descentecanyon.app.ui.common.openUrl
import fr.descentecanyon.app.ui.common.startActivitySafely
import fr.descentecanyon.app.ui.components.EmergencyIconButton
import fr.descentecanyon.app.ui.components.debitLevelLabel
import fr.descentecanyon.app.ui.components.debitRangeLabel
import fr.descentecanyon.app.ui.components.relativeDayPhrase
import fr.descentecanyon.app.ui.components.seasonPeriodsText
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.DcTimePickerDialog
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDateTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.roundToInt

/** A bottom sheet of the plan, styled as the pickers of the app; its content scrolls when long. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OutingSheet(title: String, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalDcColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = modifier,
        containerColor = colors.backgroundElevated,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.textMuted.copy(alpha = 0.4f)) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

/** The choices of the plan, one line each: the canyons, the day, the departure and the group; a tap opens each. */
@Composable
internal fun PlanSettingsCard(
    state: OutingPlanUiState,
    onCanyonsClick: () -> Unit,
    onDayClick: () -> Unit,
    onDepartureClick: () -> Unit,
    onGroupClick: () -> Unit,
) {
    val colors = LocalDcColors.current
    DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 4.dp) {
        SettingRow(
            icon = Icons.Default.Landscape,
            label = stringResource(R.string.outing_canyons_label),
            value = canyonNames(state).joinToString("\n"),
            hint = stringResource(R.string.outing_canyons_add_hint).takeIf { state.nextCanyons.isEmpty() },
            onClick = onCanyonsClick,
            modifier = Modifier.testTag(TestTags.OUTING_CANYONS_ROW),
        )
        HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 12.dp))
        SettingRow(
            icon = Icons.Default.CalendarMonth,
            label = stringResource(R.string.outing_date_label),
            value = dayLabel(state),
            onClick = onDayClick,
            modifier = Modifier.testTag(TestTags.OUTING_DAY_ROW),
        )
        HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 12.dp))
        SettingRow(
            icon = Icons.Default.DirectionsCar,
            label = stringResource(R.string.outing_departure_label),
            value = departureLabel(state),
            onClick = onDepartureClick,
            modifier = Modifier.testTag(TestTags.OUTING_DEPARTURE_ROW),
        )
        HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(horizontal = 12.dp))
        SettingRow(
            icon = Icons.Default.Groups,
            label = stringResource(R.string.outing_group_title),
            value = groupLabel(state),
            onClick = onGroupClick,
            modifier = Modifier.testTag(TestTags.OUTING_GROUP_ROW),
        )
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    val colors = LocalDcColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary)
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.textMuted)
    }
}

/** "Demain · mardi 20 octobre 2026". */
@Composable
private fun dayLabel(state: OutingPlanUiState): String {
    val locale = LocalLocale.current.platformLocale
    val date = state.choices.date
    val full = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(date)
    return when (date) {
        state.today -> stringResource(R.string.outing_day_relative, stringResource(R.string.outing_day_today), full)
        state.today.plusDays(1) -> stringResource(R.string.outing_day_relative, stringResource(R.string.outing_day_tomorrow), full)
        else -> full.replaceFirstChar { it.titlecase(locale) }
    }
}

/** "08:30 · départ de Camping du Roya", or "09:00 · arrivée au parking". */
@Composable
private fun departureLabel(state: OutingPlanUiState): String {
    val time = state.choices.anchorTime.format(rememberTimeFormatter())
    val place = state.place
    val fromPlace = place != null && (state.schedule?.anchor ?: state.choices.anchor) == OutingAnchor.LEAVE_PLACE
    return if (fromPlace) {
        stringResource(R.string.outing_departure_value_place, time, place.name)
    } else {
        stringResource(R.string.outing_departure_value_parking, time)
    }
}

/** "4 personnes · Autonome · navette 6 km". */
@Composable
private fun groupLabel(state: OutingPlanUiState): String {
    val size = state.choices.groupSize
    return listOfNotNull(
        pluralStringResource(R.plurals.outing_group_size, size, size),
        groupLevelLabel(state.choices.groupLevel),
        state.sheetShuttle?.takeIf { state.withShuttle }?.let {
            stringResource(R.string.outing_shuttle_short, it.distanceKm.toInt().coerceAtLeast(1))
        },
    ).joinToString(" · ")
}

/** A planned outing says first where it stands: planned or under way, and what the relative was told. */
@Composable
internal fun FollowStatusCard(state: OutingPlanUiState, timeFormatter: DateTimeFormatter, onNotify: () -> Unit) {
    val saved = state.savedOuting ?: return
    val colors = LocalDcColors.current
    val locale = LocalLocale.current.platformLocale
    val alert = state.alertAt?.let { timeOfOuting(it, state.choices.date, locale) }.orEmpty()
    DcCard(
        modifier = Modifier.fillMaxWidth().testTag(TestTags.OUTING_STATUS),
        variant = if (state.alertChangedSinceInformed) DcCardVariant.Warning else DcCardVariant.Condition,
        contentPadding = 14.dp,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Icon(
                when {
                    state.alertChangedSinceInformed -> Icons.Default.WarningAmber
                    state.stage == OutingStage.UNDERWAY -> Icons.Default.Hiking
                    else -> Icons.Default.CheckCircle
                },
                contentDescription = null,
                tint = if (state.alertChangedSinceInformed) colors.warning else MaterialTheme.colorScheme.primary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (state.stage == OutingStage.UNDERWAY) {
                    val back = state.expectedBack?.toLocalTime()?.format(timeFormatter).orEmpty()
                    Text(
                        stringResource(R.string.outing_status_underway, back),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(stringResource(R.string.outing_alert_time, alert), style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        stringResource(R.string.outing_status_tracked, alert),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                val informedAt = saved.informedAlertAt
                when {
                    state.alertChangedSinceInformed && informedAt != null -> {
                        val told = timeOfOuting(
                            LocalDateTime.ofInstant(informedAt, state.zone),
                            state.choices.date,
                            locale,
                        )
                        Text(stringResource(R.string.outing_status_alert_changed, told, alert), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onNotify) { Text(stringResource(R.string.outing_alert_changed_action)) }
                    }

                    saved.relativeInformed -> Text(
                        stringResource(R.string.outing_status_relative_informed),
                        style = MaterialTheme.typography.bodySmall,
                    )

                    else -> Text(
                        stringResource(R.string.outing_status_relative_not_informed),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}

/** The memo written on the canyon page (parking, gear, traps), a few lines until touched. */
@Composable
internal fun MemoCard(memo: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp, onClick = { expanded = !expanded }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.AutoMirrored.Filled.StickyNote2, contentDescription = null, tint = LocalDcColors.current.textSecondary)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.personal_note_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    memo,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else MEMO_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The one action that matters now, always at hand: confirm the outing, tell a relative, then
 * once under way say one is back or push the alert back; the emergency screen next to it.
 */
@Composable
internal fun PlanBottomBar(
    state: OutingPlanUiState,
    onActivate: () -> Unit,
    onNotify: () -> Unit,
    onEnd: () -> Unit,
    onDelay: (Int) -> Unit,
    onEmergency: () -> Unit,
) {
    val colors = LocalDcColors.current
    var delayMenu by remember { mutableStateOf(false) }
    Surface(color = colors.backgroundElevated, shadowElevation = 6.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.stage == OutingStage.NEW) {
                Text(
                    stringResource(R.string.outing_activate_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state.stage) {
                    OutingStage.NEW -> Button(
                        onClick = onActivate,
                        enabled = state.schedule != null,
                        modifier = Modifier.weight(1f).testTag(TestTags.OUTING_ACTIVATE_BUTTON),
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                        Text(stringResource(R.string.outing_activate_action), modifier = Modifier.padding(start = 8.dp))
                    }

                    OutingStage.PLANNED -> {
                        val relative = state.savedOuting?.relativeInformed != true || state.alertChangedSinceInformed
                        Button(onClick = onNotify, modifier = Modifier.weight(1f).testTag(TestTags.OUTING_NOTIFY_BUTTON)) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                            Text(
                                stringResource(if (relative) R.string.outing_notify_relative else R.string.outing_notify_other),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }

                    OutingStage.UNDERWAY -> {
                        Button(onClick = onEnd, modifier = Modifier.weight(1f).testTag(TestTags.OUTING_END_BUTTON)) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null)
                            Text(
                                stringResource(R.string.outing_end_action),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        Box {
                            OutlinedButton(onClick = { delayMenu = true }, modifier = Modifier.testTag(TestTags.OUTING_DELAY_BUTTON)) {
                                Text(stringResource(R.string.outing_delay_short), maxLines = 1)
                            }
                            DcDropdownMenu(expanded = delayMenu, onDismissRequest = { delayMenu = false }) {
                                DELAYS_MINUTES.forEach { minutes ->
                                    DcDropdownMenuItem(
                                        text = stringResource(R.string.outing_delay_by, formatMinutes(minutes.toLong())),
                                        onClick = {
                                            delayMenu = false
                                            onDelay(minutes)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                EmergencyIconButton(onClick = onEmergency)
            }
        }
    }
}

private val DELAYS_MINUTES = listOf(30, 60, 120)
private const val MEMO_LINES = 3

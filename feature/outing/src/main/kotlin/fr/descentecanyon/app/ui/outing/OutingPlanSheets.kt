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

/** Where the day starts from and when: the place (or none), the time and the drive to the parking. */
@Composable
internal fun DepartureSheet(
    state: OutingPlanUiState,
    onDismiss: () -> Unit,
    onPlaceSelected: (Long?) -> Unit,
    /** Today, now: already at the parking or about to leave. */
    onDepartNow: () -> Unit,
    onTimeSelected: (java.time.LocalTime) -> Unit,
    onManagePlaces: () -> Unit,
    onSetManualDrive: (Int?) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalDcColors.current
    var showTimePicker by remember { mutableStateOf(false) }
    val place = state.place
    val timeLabel = if (place != null) {
        stringResource(R.string.outing_anchor_leave_place, place.name)
    } else {
        stringResource(R.string.outing_anchor_arrive_parking)
    }
    if (showTimePicker) {
        DcTimePickerDialog(
            title = timeLabel,
            initialTime = state.choices.anchorTime,
            is24Hour = DateFormat.is24HourFormat(context),
            onTimeSelected = onTimeSelected,
            onDismiss = { showTimePicker = false },
        )
    }
    OutingSheet(title = stringResource(R.string.outing_departure_label), onDismiss = onDismiss) {
        Text(stringResource(R.string.outing_place_label), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Column {
            PlaceOption(label = stringResource(R.string.outing_place_none), selected = place == null, onClick = { onPlaceSelected(null) })
            state.places.forEach { option ->
                PlaceOption(label = option.name, selected = option.id == place?.id, onClick = { onPlaceSelected(option.id) })
            }
        }
        if (state.places.isEmpty()) {
            Text(stringResource(R.string.outing_place_hint), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        TextButton(onClick = onManagePlaces) {
            Icon(if (state.places.isEmpty()) Icons.Default.Add else Icons.Default.Edit, contentDescription = null)
            Text(
                stringResource(if (state.places.isEmpty()) R.string.places_add else R.string.places_manage),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        HorizontalDivider(color = colors.borderSubtle)
        Text(timeLabel, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.testTag(TestTags.OUTING_START_TIME)) {
                Icon(Icons.Default.AccessTime, contentDescription = stringResource(R.string.outing_change_time))
                Text(state.choices.anchorTime.format(rememberTimeFormatter()), modifier = Modifier.padding(start = 8.dp))
            }
            TextButton(onClick = onDepartNow, modifier = Modifier.testTag(TestTags.OUTING_DEPART_NOW)) {
                Text(stringResource(R.string.outing_depart_now))
            }
        }
        if (place != null) DriveLine(state = state, onSetManualDrive = onSetManualDrive)
    }
}

@Composable
internal fun PlaceOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** The drive to the parking, where its time comes from, the user's own time and the way there in a navigation app. */
@Composable
internal fun DriveLine(state: OutingPlanUiState, onSetManualDrive: ((Int?) -> Unit)?) {
    val context = LocalContext.current
    val colors = LocalDcColors.current
    var editing by remember { mutableStateOf(false) }
    val drive = state.drive
    if (editing && onSetManualDrive != null) {
        ManualDriveDialog(
            current = drive,
            onSave = {
                editing = false
                onSetManualDrive(it)
            },
            onDismiss = { editing = false },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    drive == null -> stringResource(R.string.outing_drive_loading)
                    state.meetingParking == null -> stringResource(R.string.outing_drive_no_parking)
                    else -> driveText(drive)
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).testTag(TestTags.OUTING_DRIVE),
            )
            val point = state.meetingParking
            if (point != null && onSetManualDrive != null) {
                IconButton(onClick = { editing = true }) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.outing_drive_edit), tint = colors.textSecondary)
                }
                IconButton(onClick = {
                    context.startActivitySafely(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            "geo:${point.latitude},${point.longitude}?q=${point.latitude},${point.longitude}".toUri(),
                        ),
                    )
                }) {
                    Icon(
                        Icons.Default.Directions,
                        contentDescription = stringResource(R.string.outing_drive_directions),
                        tint = colors.textSecondary,
                    )
                }
            }
        }
        if (drive?.source == DriveTimeSource.ROUTE) {
            Text(
                text = stringResource(R.string.outing_drive_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { context.openUrl(FIX_THE_MAP_URL) },
            )
        }
    }
}

@Composable
private fun driveText(drive: DriveTime): String {
    val duration = formatMinutes(drive.minutes.toLong())
    return when (drive.source) {
        DriveTimeSource.ROUTE -> drive.distanceKm?.let { stringResource(R.string.outing_drive_route, duration, formatKm(it)) }
            ?: stringResource(R.string.outing_drive_manual, duration)

        DriveTimeSource.MANUAL -> stringResource(R.string.outing_drive_manual, duration)

        DriveTimeSource.ESTIMATE -> stringResource(R.string.outing_drive_estimate, duration)
    }
}

@Composable
private fun ManualDriveDialog(current: DriveTime?, onSave: (Int?) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.minutes?.toString().orEmpty()) }
    val minutes = text.toIntOrNull()?.takeIf { it in DriveTime.MANUAL_RANGE }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.outing_drive_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.outing_drive_edit_body), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { value -> text = value.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(R.string.outing_drive_minutes)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(minutes) }, enabled = minutes != null) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                if (current?.source == DriveTimeSource.MANUAL) {
                    TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.outing_drive_use_route)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** The size and level of the group, and the shuttle when the sheet asks for one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupSheet(
    state: OutingPlanUiState,
    onDismiss: () -> Unit,
    onSizeSelected: (Int) -> Unit,
    onLevelSelected: (GroupLevel) -> Unit,
    onShuttleSelected: (Boolean) -> Unit,
) {
    val size = state.choices.groupSize
    OutingSheet(title = stringResource(R.string.outing_group_title), onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Groups, contentDescription = null, tint = LocalDcColors.current.textSecondary)
            IconButton(onClick = { onSizeSelected(size - 1) }, enabled = size > OutingSettings.GROUP_SIZE_RANGE.first) {
                Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.outing_group_less))
            }
            // Measured after the buttons (a large font would squeeze the + otherwise), at its own width.
            Text(
                pluralStringResource(R.plurals.outing_group_size, size, size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f, fill = false).testTag(TestTags.OUTING_GROUP_SIZE),
            )
            IconButton(onClick = { onSizeSelected(size + 1) }, enabled = size < OutingSettings.GROUP_SIZE_RANGE.last) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.outing_group_more))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GroupLevel.entries.forEach { level ->
                FilterChip(
                    selected = state.choices.groupLevel == level,
                    onClick = { onLevelSelected(level) },
                    label = { Text(groupLevelLabel(level)) },
                )
            }
        }
        state.sheetShuttle?.let { shuttle ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.outing_shuttle_title, shuttle.distanceKm.toInt().coerceAtLeast(1)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(R.string.outing_shuttle_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalDcColors.current.textSecondary,
                    )
                }
                Switch(checked = state.withShuttle, onCheckedChange = onShuttleSelected)
            }
        }
    }
}

@Composable
internal fun groupLevelLabel(level: GroupLevel): String = stringResource(
    when (level) {
        GroupLevel.AUTONOMOUS -> R.string.outing_level_autonomous
        GroupLevel.WITH_BEGINNERS -> R.string.outing_level_beginners
        GroupLevel.DISCOVERY -> R.string.outing_level_discovery
    },
)

/** The page of OpenStreetMap where anyone can report a mistake of the map, which routing services ask to show. */
internal const val FIX_THE_MAP_URL = "https://www.openstreetmap.org/fixthemap"

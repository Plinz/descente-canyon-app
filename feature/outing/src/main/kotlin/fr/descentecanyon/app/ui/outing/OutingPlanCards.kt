package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.OutingAnchor
import fr.descentecanyon.app.ui.components.EmergencyIconButton
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.DcCardVariant
import fr.descentecanyon.app.ui.design.DcDropdownMenu
import fr.descentecanyon.app.ui.design.DcDropdownMenuItem
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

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
                        // Narrow paddings and a second line: whole beside two other buttons, with large text too.
                        Button(
                            onClick = onEnd,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).testTag(TestTags.OUTING_END_BUTTON),
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null)
                            Text(
                                stringResource(R.string.outing_end_action),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        Box {
                            OutlinedButton(
                                onClick = { delayMenu = true },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.testTag(TestTags.OUTING_DELAY_BUTTON),
                            ) {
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

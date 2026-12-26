package fr.descentecanyon.app.ui.outing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.CanyonDuration
import fr.descentecanyon.app.domain.model.CanyonLink
import fr.descentecanyon.app.domain.model.DaylightCheck
import fr.descentecanyon.app.domain.model.GroupLevel
import fr.descentecanyon.app.domain.model.OutingChoices
import fr.descentecanyon.app.domain.model.OutingPhase
import fr.descentecanyon.app.domain.model.TimeSpan
import fr.descentecanyon.app.domain.model.TimeWindow
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.test.TestTags
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** One line of the day: a moment, the step that leads to the next one, or an hour that bounds the day. */
internal sealed interface DayLine {
    data class Moment(val label: String, val window: TimeWindow?, val emphasized: Boolean = false) : DayLine

    /** [canyon] counts the canyons of the outing from 0: the step of [phase] is adjusted for that one. */
    data class Step(val label: String, val span: TimeSpan?, val phase: OutingPhase? = null, val canyon: Int = 0) : DayLine

    /** An hour that bounds the day, between its moments. */
    data class Mark(val label: String, val at: LocalDateTime, val kind: DayMark) : DayLine
}

internal enum class DayMark { LIMIT, ALERT, NOW }

/**
 * The whole day on one thread: each moment at its time, the steps between them, which can be
 * lengthened or shortened for this outing, and the hours that bound the day (the latest start of the
 * descent, the sunset, the alert, and now once on site). Then where the times come from.
 */
@Composable
internal fun DayThread(
    state: OutingPlanUiState,
    now: LocalDateTime?,
    timeFormatter: DateTimeFormatter,
    onAdjust: (canyon: Int, OutingPhase, Int) -> Unit,
) {
    if (state.schedule == null) return
    val colors = LocalDcColors.current
    val lines = dayLines(state).withMarks(dayMarks(state, now))
    var adjusting by remember { mutableStateOf<DayLine.Step?>(null) }
    adjusting?.let { step ->
        val phase = step.phase ?: return@let
        // The line as computed now: the dialog follows the adjustment.
        val current = lines.filterIsInstance<DayLine.Step>().firstOrNull { it.phase == phase && it.canyon == step.canyon } ?: step
        AdjustPhaseDialog(
            title = current.label,
            span = current.span,
            adjustment = state.adjustment(step.canyon, phase),
            onAdjust = { onAdjust(step.canyon, phase, it) },
            onDismiss = { adjusting = null },
        )
    }
    Column(modifier = Modifier.testTag(TestTags.OUTING_TIMELINE)) {
        lines.forEachIndexed { index, line ->
            val isLast = index == lines.lastIndex
            when (line) {
                is DayLine.Moment -> MomentRow(line, timeFormatter, isFirst = index == 0, isLast = isLast)

                is DayLine.Mark -> MarkRow(line, timeFormatter, isLast = isLast)

                is DayLine.Step -> StepRow(
                    line = line,
                    adjustment = line.phase?.let { state.adjustment(line.canyon, it) } ?: 0,
                    onClick = line.phase?.takeIf { line.span != null }?.let { { adjusting = line } },
                )
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.outing_detail_how),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (state.nextCanyons.isEmpty()) {
            Text(
                text = stringResource(
                    R.string.outing_durations_source,
                    durationLabel(state.approach),
                    durationLabel(state.descent),
                    durationLabel(state.back),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        } else {
            val sheets = listOf(state.canyon?.canyon) + state.nextCanyons.map { it.detail?.canyon }
            sheets.zip(canyonNames(state)).forEach { (sheet, name) ->
                Text(
                    text = stringResource(
                        R.string.outing_durations_source_of,
                        name,
                        durationLabel(CanyonDuration.parse(sheet?.tempsApproche)),
                        durationLabel(CanyonDuration.parse(sheet?.tempsDescente)),
                        durationLabel(CanyonDuration.parse(sheet?.tempsRetour)),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            }
        }
        PaceBreakdown(state)
        if (state.place != null) DriveLine(state = state, onSetManualDrive = null)
    }
}

/** The hours that bound the day of [state], and [now] while the group is on site. */
@Composable
private fun dayMarks(state: OutingPlanUiState, now: LocalDateTime?): List<DayLine.Mark> {
    val date = state.choices.date
    return listOfNotNull(
        (state.daylight as? DaylightCheck.Ok)?.latestDescentStart?.let {
            DayLine.Mark(stringResource(R.string.outing_thread_latest_start), date.atTime(it), DayMark.LIMIT)
        },
        state.sunset?.let { DayLine.Mark(stringResource(R.string.outing_sunset_label), date.atTime(it), DayMark.LIMIT) },
        state.alertAt?.let { DayLine.Mark(stringResource(R.string.outing_summary_alert), it, DayMark.ALERT) },
        now?.let { DayLine.Mark(stringResource(R.string.outing_thread_now), it, DayMark.NOW) },
    )
}

/** [marks] put in the day at their time: before the first moment that comes after them, else at the end. */
internal fun List<DayLine>.withMarks(marks: List<DayLine.Mark>): List<DayLine> {
    val lines = toMutableList()
    marks.sortedBy { it.at }.forEach { mark ->
        val next = lines.indexOfFirst { line ->
            when (line) {
                is DayLine.Moment -> line.window?.estimate?.isAfter(mark.at) == true
                is DayLine.Mark -> line.at.isAfter(mark.at)
                is DayLine.Step -> false
            }
        }
        if (next < 0) lines.add(mark) else lines.add(next, mark)
    }
    return lines
}

/** The minutes the user added to a step of the [canyon]-th canyon of the outing. */
private fun OutingPlanUiState.adjustment(canyon: Int, phase: OutingPhase): Int = if (canyon == 0) {
    choices.adjustments[phase] ?: 0
} else {
    choices.nextCanyons.getOrNull(canyon - 1)?.adjustments?.get(phase) ?: 0
}

/** The names of the canyons of the outing, in their order. */
internal fun canyonNames(state: OutingPlanUiState): List<String> =
    listOf(state.canyon?.canyon?.nom.orEmpty()) + state.nextCanyons.map { it.canyon.name }

/**
 * The moments of the day and the steps between them, from the starting place back to it. With
 * several canyons, each one follows the end of the descent before: straight on, out of it and on
 * foot to the next one, or back to the car and a drive.
 */
@Composable
private fun dayLines(state: OutingPlanUiState): List<DayLine> {
    val schedule = state.schedule ?: return emptyList()
    val names = canyonNames(state)
    val chained = state.nextCanyons.isNotEmpty()
    val place = state.place?.takeIf { schedule.leavePlace != null }
    val drive = schedule.driveMinutes?.toLong()?.let(TimeSpan::exactly)
    val shuttleKm = state.sheetShuttle?.takeIf { state.withShuttle }?.distanceKm?.toInt()?.coerceAtLeast(1)
    return buildList {
        if (place != null) {
            add(DayLine.Moment(stringResource(R.string.outing_step_leave_place, place.name), TimeWindow.at(schedule.leavePlace!!)))
            add(DayLine.Step(stringResource(R.string.outing_step_drive), drive))
        }
        if (shuttleKm != null) {
            add(DayLine.Moment(stringResource(R.string.outing_step_meeting_downstream), TimeWindow.at(schedule.arriveParking)))
            add(
                DayLine.Step(
                    stringResource(R.string.outing_step_shuttle, shuttleKm),
                    schedule.spans[OutingPhase.SHUTTLE],
                    OutingPhase.SHUTTLE,
                ),
            )
            add(DayLine.Moment(stringResource(R.string.outing_step_start_parking), TimeWindow.at(schedule.arriveStartParking)))
        } else {
            add(DayLine.Moment(stringResource(R.string.outing_step_arrive_parking), TimeWindow.at(schedule.arriveParking)))
        }
        add(DayLine.Step(stringResource(R.string.outing_step_prep), schedule.spans[OutingPhase.PREP], OutingPhase.PREP))
        add(DayLine.Moment(stringResource(R.string.outing_step_start), TimeWindow.at(schedule.walkStart)))
        add(DayLine.Step(stringResource(R.string.outing_step_approach), schedule.spans[OutingPhase.APPROACH], OutingPhase.APPROACH))
        add(DayLine.Moment(descentStartLabel(names[0], chained), schedule.descentStart))
        add(DayLine.Step(stringResource(R.string.outing_step_descent), schedule.spans[OutingPhase.DESCENT], OutingPhase.DESCENT))
        add(
            DayLine.Moment(
                if (chained) {
                    stringResource(
                        R.string.outing_step_descent_end_of,
                        names[0],
                    )
                } else {
                    stringResource(R.string.outing_step_descent_end)
                },
                schedule.descentEnd,
            ),
        )
        var previousReturn = schedule.spans[OutingPhase.RETURN]
        schedule.nextCanyons.forEachIndexed { index, next ->
            val canyon = index + 1
            val name = names[canyon]
            when (next.link) {
                // No way out of the one before nor way in: only the time from one to the other (none, or the topos' one).
                CanyonLink.CONTINUOUS -> add(
                    DayLine.Step(
                        stringResource(R.string.outing_step_straight_into, name),
                        next.spans[OutingPhase.APPROACH],
                        OutingPhase.APPROACH,
                        canyon,
                    ),
                )

                CanyonLink.ON_FOOT -> {
                    // A walk the topos give replaces the way out of the canyon before.
                    if (!next.direct) {
                        add(
                            DayLine.Step(
                                stringResource(R.string.outing_step_out_of, names[index]),
                                previousReturn,
                                OutingPhase.RETURN,
                                index,
                            ),
                        )
                    }
                    add(
                        DayLine.Step(
                            stringResource(R.string.outing_step_walk_to, name),
                            next.spans[OutingPhase.APPROACH],
                            OutingPhase.APPROACH,
                            canyon,
                        ),
                    )
                }

                CanyonLink.BY_CAR -> {
                    val drive = state.nextCanyons[index].drive?.minutes?.let { formatMinutes(it.toLong()) }
                        ?: stringResource(R.string.duration_unknown)
                    add(DayLine.Step(stringResource(R.string.outing_step_return), previousReturn, OutingPhase.RETURN, index))
                    add(DayLine.Moment(stringResource(R.string.outing_step_back_at_car), next.backAtCarBefore))
                    add(DayLine.Step(stringResource(R.string.outing_step_transfer, drive), next.transfer))
                    add(DayLine.Moment(stringResource(R.string.outing_step_start_to, name), next.walkStart))
                    add(
                        DayLine.Step(
                            stringResource(R.string.outing_step_approach),
                            next.spans[OutingPhase.APPROACH],
                            OutingPhase.APPROACH,
                            canyon,
                        ),
                    )
                }
            }
            add(DayLine.Moment(descentStartLabel(name, chained), next.descentStart))
            add(DayLine.Step(stringResource(R.string.outing_step_descent), next.spans[OutingPhase.DESCENT], OutingPhase.DESCENT, canyon))
            add(DayLine.Moment(stringResource(R.string.outing_step_descent_end_of, name), next.descentEnd))
            previousReturn = next.spans[OutingPhase.RETURN]
        }
        add(DayLine.Step(stringResource(R.string.outing_step_return), previousReturn, OutingPhase.RETURN, state.nextCanyons.size))
        add(DayLine.Moment(stringResource(R.string.outing_step_back), schedule.backAtCar, emphasized = true))
        add(
            DayLine.Step(
                stringResource(if (shuttleKm != null) R.string.outing_step_pack_up_shuttle else R.string.outing_step_pack_up),
                schedule.spans[OutingPhase.PACK_UP]?.let { packUp -> schedule.shuttleBack?.let { packUp + it } ?: packUp },
                OutingPhase.PACK_UP,
            ),
        )
        add(DayLine.Moment(stringResource(R.string.outing_step_leave_parking), schedule.readyToLeave))
        if (place != null) {
            add(DayLine.Step(stringResource(R.string.outing_step_drive), drive))
            add(DayLine.Moment(stringResource(R.string.outing_step_back_place, place.name), schedule.backAtPlace))
        }
    }
}

/** "Début de la descente", or with several canyons "Début de Pissarde (partie aval)". */
@Composable
internal fun descentStartLabel(name: String, chained: Boolean): String =
    if (chained) stringResource(R.string.outing_step_descent_start_of, name) else stringResource(R.string.outing_step_descent_start)

@Composable
private fun MomentRow(line: DayLine.Moment, timeFormatter: DateTimeFormatter, isFirst: Boolean, isLast: Boolean) {
    val colors = LocalDcColors.current
    val window = line.window
    ThreadRow(
        time = window?.estimate?.format(timeFormatter) ?: "--:--",
        dot = if (line.emphasized) MOMENT_DOT + 4.dp else MOMENT_DOT,
        color = MaterialTheme.colorScheme.primary,
        above = !isFirst,
        below = !isLast,
    ) {
        Text(
            line.label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (line.emphasized) FontWeight.Bold else FontWeight.SemiBold,
        )
        when {
            window == null -> Text(
                stringResource(R.string.outing_step_unknown),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )

            window.earliest != window.latest -> Text(
                stringResource(R.string.outing_window, window.earliest.format(timeFormatter), window.latest.format(timeFormatter)),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun MarkRow(line: DayLine.Mark, timeFormatter: DateTimeFormatter, isLast: Boolean) {
    val colors = LocalDcColors.current
    val color = when (line.kind) {
        DayMark.LIMIT -> colors.textMuted
        DayMark.ALERT -> MaterialTheme.colorScheme.error
        DayMark.NOW -> colors.warning
    }
    ThreadRow(
        time = line.at.format(timeFormatter),
        dot = if (line.kind == DayMark.LIMIT) LIMIT_DOT else MOMENT_DOT,
        color = color,
        timeColor = if (line.kind == DayMark.LIMIT) colors.textSecondary else color,
        above = true,
        below = !isLast,
    ) {
        Text(
            line.label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (line.kind == DayMark.LIMIT) FontWeight.Normal else FontWeight.Bold,
            color = if (line.kind == DayMark.LIMIT) colors.textSecondary else color,
        )
    }
}

/** One time of the day beside its dot on the thread. */
@Composable
private fun ThreadRow(
    time: String,
    dot: Dp,
    color: Color,
    above: Boolean,
    below: Boolean,
    timeColor: Color = LocalDcColors.current.textPrimary,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().thread(above = above, below = below, dot = dot, color = color).padding(vertical = 6.dp)) {
        Text(
            time,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = timeColor,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.bodyLarge.fontSize),
            modifier = Modifier.width(TIME_COLUMN),
        )
        Column(modifier = Modifier.weight(1f).padding(start = THREAD_COLUMN), content = content)
    }
}

/** The thread behind a row, and the dot of its time when it has one. */
@Composable
private fun Modifier.thread(above: Boolean, below: Boolean, dot: Dp? = null, color: Color = Color.Unspecified): Modifier {
    val lineColor = LocalDcColors.current.borderStrong.copy(alpha = 0.5f)
    val dotCenter = with(LocalDensity.current) { 6.dp.toPx() + MaterialTheme.typography.bodyLarge.lineHeight.toPx() / 2 }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return drawBehind {
        val fromStart = (TIME_COLUMN + THREAD_COLUMN / 2).toPx()
        val x = if (isRtl) size.width - fromStart else fromStart
        val top = if (above) 0f else dotCenter
        val bottom = if (below) size.height else dotCenter
        drawLine(lineColor, Offset(x, top), Offset(x, bottom), strokeWidth = 2.dp.toPx())
        if (dot != null) drawCircle(color, radius = dot.toPx() / 2, center = Offset(x, dotCenter))
    }
}

/** What takes the time between two moments; with a pencil when it can be adjusted. */
@Composable
private fun StepRow(line: DayLine.Step, adjustment: Int, onClick: (() -> Unit)?) {
    val colors = LocalDcColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .thread(above = true, below = true)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = if (onClick != null) 40.dp else 32.dp)
            .padding(start = TIME_COLUMN + THREAD_COLUMN),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val duration = line.span?.let { formatMinutes(it.likely) } ?: stringResource(R.string.duration_unknown)
        val text = if (adjustment != 0) {
            stringResource(R.string.outing_step_adjusted, line.label, duration, signedMinutes(adjustment))
        } else {
            stringResource(R.string.outing_step_duration, line.label, duration)
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (adjustment != 0) MaterialTheme.colorScheme.primary else colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) {
            Icon(
                Icons.Default.Edit,
                contentDescription = stringResource(R.string.outing_step_adjust),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** "+30 min", "−15 min". */
internal fun signedMinutes(minutes: Int): String = (if (minutes > 0) "+" else "−") + formatMinutes(kotlin.math.abs(minutes).toLong())

/** Where the times of the group come from: its coefficients and the user's own pace. */
@Composable
private fun PaceBreakdown(state: OutingPlanUiState) {
    val pace = state.pace
    val locale = LocalLocale.current.platformLocale
    val colors = LocalDcColors.current
    val parts = buildList {
        if (pace.groupFactor != 1.0) {
            add(pluralStringResource(R.plurals.outing_pace_group, pace.groupSize, pace.groupSize, formatFactor(pace.groupFactor, locale)))
        }
        if (pace.levelFactor != 1.0) {
            add(
                stringResource(
                    if (pace.level == GroupLevel.DISCOVERY) R.string.outing_pace_discovery else R.string.outing_pace_beginners,
                    formatFactor(pace.levelFactor, locale),
                ),
            )
        }
    }
    if (parts.isNotEmpty()) {
        Text(
            stringResource(
                R.string.outing_pace_descent,
                formatFactor(pace.groupFactor * pace.levelFactor, locale),
                parts.joinToString(", "),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
        )
    }
    pace.personalPace?.let { personal ->
        Text(
            pluralStringResource(R.plurals.outing_pace_personal, personal.outings, formatFactor(personal.ratio, locale), personal.outings),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
        )
    }
}

@Composable
private fun AdjustPhaseDialog(title: String, span: TimeSpan?, adjustment: Int, onAdjust: (Int) -> Unit, onDismiss: () -> Unit) {
    val step = OutingChoices.ADJUSTMENT_STEP_MINUTES
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                span?.let {
                    Text(stringResource(R.string.outing_adjust_current, spanLabel(it)), style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepButton(label = "−$step", onClick = { onAdjust(adjustment - step) })
                    // Weighted, so measured after the buttons: a long text wraps instead of squeezing the last one.
                    Text(
                        if (adjustment == 0) stringResource(R.string.outing_adjust_none) else signedMinutes(adjustment),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    StepButton(label = "+$step", onClick = { onAdjust(adjustment + step) })
                }
                Text(
                    stringResource(R.string.outing_adjust_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDcColors.current.textSecondary,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            if (adjustment != 0) TextButton(onClick = { onAdjust(0) }) { Text(stringResource(R.string.outing_adjust_reset)) }
        },
    )
}

/** "−15", "+15": narrower than the default padding, to leave the text between them a line in a dialog. */
@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        Text(label, maxLines = 1)
    }
}

private val TIME_COLUMN = 64.dp
private val THREAD_COLUMN = 28.dp
private val MOMENT_DOT = 12.dp
private val LIMIT_DOT = 8.dp

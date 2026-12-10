package fr.descentecanyon.app.ui.outing

import android.content.res.Resources
import androidx.annotation.StringRes
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AccidentCircumstance
import fr.descentecanyon.app.domain.model.AccidentReport
import fr.descentecanyon.app.domain.model.BreathingTrouble
import fr.descentecanyon.app.domain.model.InjuryArea
import fr.descentecanyon.app.domain.model.Responsiveness
import fr.descentecanyon.app.domain.model.VictimCheck
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The lines of the report for the text message, only what was answered. */
internal fun reportMessageLines(resources: Resources, report: AccidentReport, peopleOnSite: Int?, locale: Locale): List<String> {
    val state = listOfNotNull(
        report.conscious?.let { resources.getString(if (it) R.string.emergency_state_conscious else R.string.emergency_state_unconscious) },
        report.breathing?.let {
            resources.getString(if (it) R.string.emergency_state_breathing else R.string.emergency_state_not_breathing)
        },
        report.heavyBleeding?.let {
            resources.getString(if (it) R.string.emergency_state_bleeding else R.string.emergency_state_not_bleeding)
        },
        report.canWalk?.let { resources.getString(if (it) R.string.emergency_state_can_walk else R.string.emergency_state_cannot_walk) },
    )
    return listOfNotNull(
        report.accidentTime?.let { resources.getString(R.string.emergency_sms_time, formatClock(it, locale)) },
        report.injuredCount?.let { resources.getString(R.string.emergency_sms_injured, it) },
        peopleOnSite?.let { resources.getString(R.string.emergency_sms_people, it) },
        report.circumstances.takeIf { it.isNotEmpty() }?.let { circumstances ->
            resources.getString(
                R.string.emergency_sms_circumstances,
                AccidentCircumstance.entries.filter {
                    it in circumstances
                }.joinToString(", ") { resources.getString(circumstanceLabel(it)) },
            )
        },
        state.takeIf { it.isNotEmpty() }?.let { resources.getString(R.string.emergency_sms_state, it.joinToString(", ")) },
        report.injuries.takeIf { it.isNotEmpty() }?.let { injuries ->
            resources.getString(
                R.string.emergency_sms_injuries,
                InjuryArea.entries.filter { it in injuries }.joinToString(", ") { resources.getString(injuryLabel(it)) },
            )
        },
        report.waterRising?.let {
            resources.getString(if (it) R.string.emergency_sms_water_rising else R.string.emergency_sms_water_steady)
        },
        report.location.trim().takeIf { it.isNotEmpty() }?.let { resources.getString(R.string.emergency_sms_location, it) },
    )
}

/** The follow-up to send to the rescuers or a relative, oldest look first. */
internal fun followUpMessage(resources: Resources, checks: List<VictimCheck>, canyonName: String?, locale: Locale): String = (
    listOf(
        canyonName?.let { resources.getString(R.string.emergency_followup_share_header_canyon, it) }
            ?: resources.getString(R.string.emergency_followup_share_header),
    ) +
        checks.sortedBy { it.at }.map { check ->
            listOf(formatClock(check.at, locale), checkDetails(resources, check)).filter { it.isNotEmpty() }.joinToString(" : ")
        }
    ).joinToString("\n")

/** "répond : confuse · gêne pour respirer : un peu · douleur 6/10 · a froid · note". */
internal fun checkDetails(resources: Resources, check: VictimCheck): String = listOfNotNull(
    check.responds?.let { resources.getString(R.string.emergency_followup_line_responds, resources.inLine(responsivenessLabel(it))) },
    check.breathing?.let { resources.getString(R.string.emergency_followup_line_breathing, resources.inLine(breathingLabel(it))) },
    check.pain?.let { resources.getString(R.string.emergency_followup_line_pain, it) },
    check.cold?.let { resources.getString(if (it) R.string.emergency_followup_line_cold else R.string.emergency_followup_line_warm) },
    check.note.takeIf { it.isNotBlank() },
).joinToString(" · ")

/** A chip label inside a sentence: "Confuse" read as "confuse". */
private fun Resources.inLine(@StringRes label: Int): String {
    val locale = configuration.locales[0] ?: Locale.ROOT
    return getString(label).replaceFirstChar { it.lowercase(locale) }
}

internal fun formatClock(instant: Instant, locale: Locale): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(instant.atZone(ZoneId.systemDefault()))

@StringRes
internal fun circumstanceLabel(circumstance: AccidentCircumstance): Int = when (circumstance) {
    AccidentCircumstance.FALL -> R.string.emergency_circumstance_fall
    AccidentCircumstance.JUMP -> R.string.emergency_circumstance_jump
    AccidentCircumstance.SLIDE -> R.string.emergency_circumstance_slide
    AccidentCircumstance.STUCK_ON_ROPE -> R.string.emergency_circumstance_stuck_on_rope
    AccidentCircumstance.DROWNING -> R.string.emergency_circumstance_drowning
    AccidentCircumstance.ROCKFALL -> R.string.emergency_circumstance_rockfall
    AccidentCircumstance.FLOOD -> R.string.emergency_circumstance_flood
    AccidentCircumstance.COLD_EXHAUSTION -> R.string.emergency_circumstance_cold
    AccidentCircumstance.ILLNESS -> R.string.emergency_circumstance_illness
}

@StringRes
internal fun injuryLabel(area: InjuryArea): Int = when (area) {
    InjuryArea.HEAD -> R.string.emergency_injury_head
    InjuryArea.BACK_NECK -> R.string.emergency_injury_back_neck
    InjuryArea.ARM_SHOULDER -> R.string.emergency_injury_arm
    InjuryArea.LEG_ANKLE -> R.string.emergency_injury_leg
    InjuryArea.BLEEDING_WOUND -> R.string.emergency_injury_bleeding
}

@StringRes
internal fun responsivenessLabel(value: Responsiveness): Int = when (value) {
    Responsiveness.NORMAL -> R.string.emergency_followup_responds_normal
    Responsiveness.CONFUSED -> R.string.emergency_followup_responds_confused
    Responsiveness.NONE -> R.string.emergency_followup_responds_none
}

@StringRes
internal fun breathingLabel(value: BreathingTrouble): Int = when (value) {
    BreathingTrouble.NONE -> R.string.emergency_followup_breathing_none
    BreathingTrouble.SOME -> R.string.emergency_followup_breathing_some
    BreathingTrouble.SEVERE -> R.string.emergency_followup_breathing_severe
}

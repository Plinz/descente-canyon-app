package fr.descentecanyon.app.domain.model

import java.time.Instant
import java.time.LocalDate

/** Three buckets of the high-flow risk shown with an estimate. */
enum class PredictedDebitLevel {
    LOW,
    MEDIUM,
    HIGH,
}

/** The estimate of one day: the risk bucket, the most likely level and the probability of each. */
data class DailyDebitPrediction(
    val date: LocalDate,
    val horizonDays: Int,
    val level: PredictedDebitLevel,
    val probabilities: Map<PredictedDebitLevel, Double>,
    val highThreshold: Double,
    val ordinalScore: Double? = null,
    val ordinalLevel: NiveauDebit? = null,
    /** Probability of each flow level, SEC to CRUE. */
    val levelProbabilities: Map<NiveauDebit, Double> = emptyMap(),
) {
    /**
     * When the model hesitates (the predicted level has less than [UNCERTAIN_LEVEL_PROBABILITY]),
     * the predicted level and its most likely neighbour, lowest first. A range is right more often
     * than a single level in that case (88 % against 84 %, see docs/debit-prediction-model.md).
     */
    fun likelyRange(): DebitLevelRange? {
        val level = ordinalLevel ?: return null
        val index = ORDINAL_DEBIT_LEVELS.indexOf(level)
        val probability = levelProbabilities[level] ?: return null
        if (index < 0 || probability >= UNCERTAIN_LEVEL_PROBABILITY) return null
        val below = ORDINAL_DEBIT_LEVELS.getOrNull(index - 1)
        val above = ORDINAL_DEBIT_LEVELS.getOrNull(index + 1)
        val belowProbability = below?.let { levelProbabilities[it] } ?: 0.0
        val aboveProbability = above?.let { levelProbabilities[it] } ?: 0.0
        return when {
            belowProbability <= 0.0 && aboveProbability <= 0.0 -> null
            aboveProbability >= belowProbability && above != null -> DebitLevelRange(level, above)
            below != null -> DebitLevelRange(below, level)
            else -> null
        }
    }

    /**
     * The level whose colour what is shown takes: the predicted level, or the higher end of
     * [likelyRange]. A range reads as a warning of its worst case ("Gros à très gros" red, "Très
     * gros à crue" black), and two ranges sharing their predicted level do not look the same.
     */
    fun shownColorLevel(): NiveauDebit? = likelyRange()?.high ?: ordinalLevel

    /** Probability that the flow is what is shown: the predicted level, or [likelyRange] when there is one. */
    fun shownProbability(): Double? {
        val level = ordinalLevel ?: return null
        val shown = likelyRange()?.let { listOf(it.low, it.high) } ?: listOf(level)
        return shown.map { levelProbabilities[it] ?: return null }.sum()
    }

    /**
     * What is shown (the predicted level, or both ends of [likelyRange]) lies within [min] to [max], either
     * left open. A [max] below GROS also leaves out a flagged high-flow risk, which the canyon page warns of.
     */
    fun isShownWithin(min: NiveauDebit?, max: NiveauDebit?): Boolean {
        val predicted = ordinalLevel ?: return false
        val range = likelyRange()
        val low = ORDINAL_DEBIT_LEVELS.indexOf(range?.low ?: predicted)
        val high = ORDINAL_DEBIT_LEVELS.indexOf(range?.high ?: predicted)
        val lowest = min?.let(ORDINAL_DEBIT_LEVELS::indexOf)?.takeIf { it >= 0 } ?: 0
        val highest = max?.let(ORDINAL_DEBIT_LEVELS::indexOf)?.takeIf { it >= 0 } ?: ORDINAL_DEBIT_LEVELS.lastIndex
        if (low < lowest || high > highest) return false
        return level != PredictedDebitLevel.HIGH || highest >= ORDINAL_DEBIT_LEVELS.indexOf(NiveauDebit.GROS)
    }

    /**
     * How often what is shown turns out right, from [shownProbability]. The model probabilities are
     * calibrated: in walk-forward evaluation (2023 → Oct. 2026) the shown level or range was right
     * 92 % of the time for HIGH, 77 % for MEDIUM and 64 % for LOW (docs/debit-prediction-model.md).
     */
    fun confidence(): PredictionConfidence? = shownProbability()?.let { probability ->
        when {
            probability >= HIGH_CONFIDENCE_PROBABILITY -> PredictionConfidence.HIGH
            probability >= MEDIUM_CONFIDENCE_PROBABILITY -> PredictionConfidence.MEDIUM
            else -> PredictionConfidence.LOW
        }
    }

    companion object {
        const val UNCERTAIN_LEVEL_PROBABILITY = 0.6
        const val HIGH_CONFIDENCE_PROBABILITY = 0.85
        const val MEDIUM_CONFIDENCE_PROBABILITY = 0.70
    }
}

enum class PredictionConfidence {
    HIGH,
    MEDIUM,
    LOW,
}

/** Two adjacent flow levels, [low] below [high]. */
data class DebitLevelRange(val low: NiveauDebit, val high: NiveauDebit)

/** Flow levels in increasing order, as predicted by the model. */
val ORDINAL_DEBIT_LEVELS: List<NiveauDebit> = listOf(
    NiveauDebit.SEC,
    NiveauDebit.FILET,
    NiveauDebit.CORRECT,
    NiveauDebit.GROS,
    NiveauDebit.TRES_GROS,
    NiveauDebit.CRUE,
)

/**
 * The flow estimates of a canyon for today and the next days, as the app's server computed them (a
 * few times a day, and again within a quarter of an hour of a new report).
 */
data class CanyonDebitPredictions(
    /** Time zone of the canyon: its days are the days of the estimates. */
    val timezone: String,
    val ordinalCutpoints: List<Double> = emptyList(),
    val predictions: List<DailyDebitPrediction>,
    /** When the estimates were computed. */
    val computedAt: Instant,
    /**
     * The estimates kept on the phone from an earlier file (no network, or no newer file yet): its
     * days still to come, today first.
     */
    val isFromCache: Boolean = false,
    /** What the estimate of the first day was computed from. */
    val basis: DebitPredictionBasis? = null,
    /** How often the estimate was right on this canyon over the test seasons, when it has enough reports. */
    val reliability: DebitPredictionReliability? = null,
    /** A dam, an intake or a hydro plant known to change the flow of this canyon, which the estimate does not see. */
    val flowRegulation: FlowRegulation? = null,
    /** The flow measured on the canyon's river, when a gauge on it agrees with the canyon's reports. */
    val measuredFlow: MeasuredRiverFlow? = null,
) {
    /** The estimate of [date], if it is one of the days computed. */
    fun forDate(date: LocalDate): DailyDebitPrediction? = predictions.firstOrNull { it.date == date }
}

/**
 * The main inputs of an estimate, as the model saw them (reports and gauges known up to yesterday),
 * shown so that the user can judge it: an estimate without recent reports leans on the weather alone.
 */
data class DebitPredictionBasis(
    /** Last report of the canyon taken into account, null when it has none. */
    val lastReportDate: LocalDate? = null,
    val lastReportLevel: NiveauDebit? = null,
    /** Reports of the canyon in the last 30 days. */
    val reportsLast30Days: Int = 0,
    /** Reports of the canyons within 30 km in the last 7 days. */
    val neighborReports: Int = 0,
    /** How far above (positive) or below their usual level these reports are, in levels. */
    val neighborAnomaly: Double? = null,
    /** Rain of the 3 days before and forecast for the day (mm, weather model of the watershed). */
    val rainLast3DaysMm: Double? = null,
    val rainOnDayMm: Double? = null,
    /** Rain gauges within 25 km read (daily network). */
    val rainGaugeCount: Int = 0,
    /** Yesterday's rain at the nearby automatic gauges (mm), when published. */
    val yesterdayGaugeRainMm: Double? = null,
    /** Simulated snowpack of the watershed (mm of water) and what melted in the last 7 days (mm). */
    val snowWaterMm: Double? = null,
    val snowMelt7DaysMm: Double? = null,
) {
    /** No report at all on the canyon: the estimate leans on its massif and neighbours. */
    val usesAreaContext: Boolean get() = lastReportDate == null
}

/** How a dam, an intake or a hydro plant changes the flow of a canyon (hand-read from its sheet and reports). */
enum class FlowRegulation {
    /** Water can be released into the canyon, at any time. */
    RELEASES,

    /** The exit or the way back follows a river with dam releases (the Verdon, for one). */
    EXIT_RELEASES,

    /** An intake or a dam takes or sets part of the flow: it can be lower than usual, or rise when it stops. */
    REGULATED,
}

/** Walk-forward check of the estimate on one canyon: of [reportCount] reports, what was shown was right [shownRight] times. */
data class DebitPredictionReliability(val reportCount: Int, val shownRight: Int, val firstYear: Int, val lastYear: Int) {
    val shownRightFraction: Double get() = if (reportCount == 0) 0.0 else shownRight.toDouble() / reportCount
}

/**
 * The discharge measured at a river gauge: on the canyon's own river, downstream of the canyon or
 * inside its catchment, or else on a neighbouring river whose flow follows the canyon's reports
 * ([isNeighbour]). A river flow, never the canyon's. It is read against [zones], the flows at the
 * gauge of the levels reported on this canyon, or without them against [usual] and [reports].
 */
data class MeasuredRiverFlow(
    val stationName: String,
    val river: String?,
    /** The gauge is inside the canyon's catchment (upstream), else downstream on the same river. */
    val isUpstream: Boolean,
    /** Distance along the rivers from the canyon's exit down to the gauge, when downstream. */
    val kmDownstream: Double?,
    /** The latest measure (every 15 minutes, about half an hour late), null when none today. */
    val flowM3s: Double?,
    val measuredAt: Instant?,
    /** The measure 24 hours before [measuredAt], for the trend. */
    val flow24hBeforeM3s: Double?,
    /** Yesterday's daily mean. */
    val yesterdayMeanM3s: Double?,
    /** Increasing, contiguous, only when the canyon's reports agree with the gauge. */
    val zones: List<FlowZone> = emptyList(),
    /** Daily means of the days before the file was computed, oldest first, days without one left out. */
    val history: List<DailyFlow> = emptyList(),
    /** Who measures it, credited under the measure. */
    val source: RiverGaugeSource = RiverGaugeSource.HUBEAU,
    /** The gauge is on another river than the canyon's. */
    val isNeighbour: Boolean = false,
    /** Distance to that other river's gauge, as the crow flies. */
    val neighbourKm: Double? = null,
    val usual: UsualFlows? = null,
    /** The canyon's latest reports and the gauge on their day, newest first. */
    val reports: List<GaugeReport> = emptyList(),
) {
    /** The flow compared: the latest measure, else yesterday's mean. */
    val shownFlowM3s: Double? get() = flowM3s ?: yesterdayMeanM3s

    /** Rising or falling by more than [TREND_RATIO] over 24 hours, else steady (null without both values). */
    val trend: FlowTrend?
        get() {
            val now = flowM3s ?: return null
            val before = flow24hBeforeM3s?.takeIf { it > 0.0 } ?: return null
            return when {
                now >= before * TREND_RATIO -> FlowTrend.RISING
                now * TREND_RATIO <= before -> FlowTrend.FALLING
                else -> FlowTrend.STEADY
            }
        }

    /** How [shownFlowM3s] compares with the gauge's own days, null with zones, which say more. */
    val usualBand: UsualBand?
        get() {
            val flow = shownFlowM3s ?: return null
            return usual?.takeIf { zones.isEmpty() }?.bandOf(flow)
        }

    /** Where [shownFlowM3s] falls among [zones], null without zones. */
    val position: ZonePosition?
        get() = shownFlowM3s?.let { zones.positionOf(it) }

    companion object {
        const val TREND_RATIO = 1.15
    }
}

enum class FlowTrend { RISING, FALLING, STEADY }

/** The flows 10, 25, 75 and 90 % of a gauge's days stay under, in m³/s. */
data class UsualFlows(val veryLowM3s: Double, val lowM3s: Double, val highM3s: Double, val veryHighM3s: Double) {
    fun bandOf(flowM3s: Double): UsualBand = when {
        flowM3s < veryLowM3s -> UsualBand.VERY_LOW
        flowM3s < lowM3s -> UsualBand.LOW
        flowM3s <= highM3s -> UsualBand.USUAL
        flowM3s <= veryHighM3s -> UsualBand.HIGH
        else -> UsualBand.VERY_HIGH
    }
}

enum class UsualBand { VERY_LOW, LOW, USUAL, HIGH, VERY_HIGH }

/** A report of the canyon and the flow at the gauge that day. */
data class GaugeReport(val date: LocalDate, val level: NiveauDebit, val flowM3s: Double)

enum class RiverGaugeSource {
    HUBEAU,
    SAIH_EBRO,
    BAFU,
    ACA,
    ARPA_PIEMONTE,
    ARPA_LOMBARDIA,
    ARSO,
    SAIH_GUADALQUIVIR,
    HIDROSUR,
    EHYD,
    BOLZANO,
    VIGICRUES_REUNION,
}

/**
 * The flows at the gauge that go with the levels [low] to [high] reported on the canyon (two or
 * more when the gauge does not tell them apart): [fromM3s] to [toM3s], without end when null.
 */
data class FlowZone(val low: NiveauDebit, val high: NiveauDebit, val fromM3s: Double, val toM3s: Double?)

/** Where [flowM3s] falls among these zones (increasing, contiguous), null without zones. */
fun List<FlowZone>.positionOf(flowM3s: Double): ZonePosition? {
    val first = firstOrNull() ?: return null
    if (flowM3s < first.fromM3s) return ZonePosition.Below(first)
    val last = last()
    if (last.toM3s != null && flowM3s > last.toM3s) return ZonePosition.Above(last)
    return ZonePosition.Within(last { flowM3s >= it.fromM3s })
}

/** Where a flow falls: within a zone, or beyond the flows of every report. */
sealed interface ZonePosition {
    val zone: FlowZone

    data class Within(override val zone: FlowZone) : ZonePosition

    data class Below(override val zone: FlowZone) : ZonePosition

    data class Above(override val zone: FlowZone) : ZonePosition
}

/** The mean flow at a gauge over one (UTC) day. */
data class DailyFlow(val date: LocalDate, val flowM3s: Double)

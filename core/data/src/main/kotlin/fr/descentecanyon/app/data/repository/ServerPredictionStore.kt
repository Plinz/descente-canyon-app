package fr.descentecanyon.app.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.data.remote.backend.LiveCheckDto
import fr.descentecanyon.app.data.remote.backend.LiveRiversDto
import fr.descentecanyon.app.data.remote.backend.ServerCanyonPredictionDto
import fr.descentecanyon.app.data.remote.backend.ServerFlowZoneDto
import fr.descentecanyon.app.data.remote.backend.ServerPredictionsDto
import fr.descentecanyon.app.data.remote.backend.ServerRiverGaugeDto
import fr.descentecanyon.app.domain.model.CanyonDebitPredictions
import fr.descentecanyon.app.domain.model.DailyDebitPrediction
import fr.descentecanyon.app.domain.model.DailyFlow
import fr.descentecanyon.app.domain.model.DebitLiveCheck
import fr.descentecanyon.app.domain.model.DebitLiveCheckHorizon
import fr.descentecanyon.app.domain.model.DebitPredictionBasis
import fr.descentecanyon.app.domain.model.DebitPredictionReliability
import fr.descentecanyon.app.domain.model.FlowZone
import fr.descentecanyon.app.domain.model.GaugeReport
import fr.descentecanyon.app.domain.model.MeasuredRiverFlow
import fr.descentecanyon.app.domain.model.ORDINAL_DEBIT_LEVELS
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.RiverGaugeSource
import fr.descentecanyon.app.domain.model.UsualFlows
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The debit estimates the server computed for every canyon, kept as downloaded (gzipped JSON,
 * checked against the signed manifest) and read once in memory.
 *
 * The file is current while its first day is today in the canyon's time zone and it is less than
 * [MAX_AGE] old. Older, up to [KEPT_MAX_AGE] (no network in the mountains, no newer file yet), its
 * days still to come are shown as an earlier estimate.
 *
 * The latest flows of the river gauges come in a small file of their own, read more often: they
 * replace those of the estimates when they are newer.
 */
@Singleton
class ServerPredictionStore internal constructor(private val directory: File, private val json: Json, private val clock: Clock) {
    @Inject
    constructor(@ApplicationContext context: Context, json: Json, clock: Clock) :
        this(File(context.noBackupFilesDir, DIRECTORY_NAME), json, clock)

    private val file: File get() = File(directory, FILE_NAME)
    private val shaFile: File get() = File(directory, SHA_FILE_NAME)

    @Volatile
    private var loaded: Pair<String, ServerPredictionsDto>? = null

    private val riversFile: File get() = File(directory, RIVERS_FILE_NAME)
    private val riversShaFile: File get() = File(directory, RIVERS_SHA_FILE_NAME)

    @Volatile
    private var loadedRivers: Pair<String, LiveRiversDto>? = null

    private val _revision = MutableStateFlow(0)

    /** Changes each time newer estimates or river flows are kept. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun installedSha256(): String? = shaOf(shaFile)

    fun installedRiversSha256(): String? = shaOf(riversShaFile)

    private fun shaOf(file: File): String? = file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

    /** Keeps [gzipped] (already checked against the manifest) as the estimates in use. */
    @Synchronized
    fun install(gzipped: ByteArray, sha256: String) {
        val parsed = decode(gzipped)
        write(gzipped, file)
        shaFile.writeText(sha256)
        loaded = sha256 to parsed
        _revision.update { it + 1 }
    }

    /** Keeps [gzipped] (already checked against the manifest) as the latest river flows. */
    @Synchronized
    fun installRivers(gzipped: ByteArray, sha256: String) {
        val parsed = decodeRivers(gzipped)
        write(gzipped, riversFile)
        riversShaFile.writeText(sha256)
        loadedRivers = sha256 to parsed
        _revision.update { it + 1 }
    }

    private fun write(gzipped: ByteArray, file: File) {
        directory.mkdirs()
        val partial = File(directory, "${file.name}.part")
        partial.writeBytes(gzipped)
        if (!partial.renameTo(file)) {
            partial.delete()
            throw IOException("Cannot keep ${file.name}")
        }
    }

    @Synchronized
    fun clear() {
        loaded = null
        loadedRivers = null
        directory.deleteRecursively()
    }

    /** The estimate of [canyonId]: today's, or the days still to come of an earlier file; null without any. */
    fun predictions(canyonId: Int, reliability: DebitPredictionReliability? = null): CanyonDebitPredictions? {
        val estimates = kept() ?: return null
        val canyon = estimates.canyons[canyonId.toString()] ?: return null
        return runCatching { toDomain(estimates, canyon, reliability, clock.instant(), rivers()?.gauges.orEmpty()) }.getOrNull()
    }

    /**
     * The estimates of [date] for [canyonIds], by canyon id, read without building the whole
     * estimate of each canyon, so a list of thousands of canyons costs a few milliseconds. Only a
     * day still to come in the canyon's time zone.
     */
    fun dailyFor(canyonIds: Collection<Int>, date: LocalDate): Map<Int, DailyDebitPrediction> {
        val estimates = kept() ?: return emptyMap()
        val now = clock.instant()
        val wanted = date.toString()
        val todayByZone = HashMap<String, LocalDate>()
        val result = HashMap<Int, DailyDebitPrediction>()
        for (canyonId in canyonIds) {
            val canyon = estimates.canyons[canyonId.toString()] ?: continue
            val today = todayByZone.getOrPut(canyon.tz) { now.atZone(zoneOf(canyon.tz)).toLocalDate() }
            if (date.isBefore(today)) continue
            val day = canyon.allDays().firstOrNull { it.firstOrNull()?.jsonPrimitive?.content == wanted } ?: continue
            runCatching { dailyPrediction(day, today) }.getOrNull()?.let { result[canyonId] = it }
        }
        return result
    }

    /** Epoch day of the last report the server knew for [canyonId] when it computed its estimate. */
    fun lastReportDay(canyonId: Int): Long? = kept()?.canyons?.get(canyonId.toString())?.last

    /** A river gauge is published for [canyonId], whether or not it measured lately. */
    fun hasGauge(canyonId: Int): Boolean = kept()?.canyons?.get(canyonId.toString())?.shownGauge() != null

    fun liveCheck(): DebitLiveCheck? = estimates()?.liveCheck?.let(::toDomain)

    /** The file, while it may still cover today. */
    private fun kept(): ServerPredictionsDto? = estimates()?.takeIf { age(it) < KEPT_MAX_AGE }

    private fun age(file: ServerPredictionsDto): Duration = Duration.between(Instant.ofEpochSecond(file.computedAt), clock.instant())

    @Synchronized
    private fun estimates(): ServerPredictionsDto? {
        val sha = installedSha256() ?: return null
        loaded?.takeIf { it.first == sha }?.let { return it.second }
        val parsed = runCatching { decode(file.readBytes()) }.getOrNull() ?: return null
        loaded = sha to parsed
        return parsed
    }

    @Synchronized
    private fun rivers(): LiveRiversDto? {
        val sha = installedRiversSha256() ?: return null
        loadedRivers?.takeIf { it.first == sha }?.let { return it.second }
        val parsed = runCatching { decodeRivers(riversFile.readBytes()) }.getOrNull() ?: return null
        loadedRivers = sha to parsed
        return parsed
    }

    private fun decodeRivers(gzipped: ByteArray): LiveRiversDto {
        val parsed = json.decodeFromString(LiveRiversDto.serializer(), unzip(gzipped))
        require(parsed.schema == RIVERS_SCHEMA) { "Unknown rivers schema ${parsed.schema}" }
        return parsed
    }

    private fun unzip(gzipped: ByteArray): String =
        GZIPInputStream(gzipped.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun decode(gzipped: ByteArray): ServerPredictionsDto {
        val parsed = json.decodeFromString(ServerPredictionsDto.serializer(), unzip(gzipped))
        require(parsed.schema == SCHEMA) { "Unknown estimates schema ${parsed.schema}" }
        return parsed
    }

    internal companion object {
        const val SCHEMA = 1
        const val RIVERS_SCHEMA = 1
        private const val DIRECTORY_NAME = "server-predictions"
        private const val FILE_NAME = "predictions.json.gz"
        private const val SHA_FILE_NAME = "predictions.sha256"
        private const val RIVERS_FILE_NAME = "rivers.json.gz"
        private const val RIVERS_SHA_FILE_NAME = "rivers.sha256"
        private const val HIGH_RANK = 3
        private const val LOW_RANK = 1

        /** The server runs four times a day: a file older than this one missed two runs. */
        val MAX_AGE: Duration = Duration.ofHours(14)

        /** A river measure older than this is not shown as the current flow. */
        val MEASURE_MAX_AGE: Duration = Duration.ofHours(12)

        private const val USUAL_VALUES = 4

        /** A file estimates today and the next four days: after that it has nothing left to show. */
        val KEPT_MAX_AGE: Duration = Duration.ofDays(4)

        private fun ServerCanyonPredictionDto.allDays(): List<JsonArray> = days + later

        private fun ServerCanyonPredictionDto.shownGauge(): ServerRiverGaugeDto? = nearGauge ?: flowGauge ?: riverGauge ?: gauge

        /** The gauge with the flow of [live] (`[epoch second, m³/s, 24 h before]`) when it is newer. */
        private fun ServerRiverGaugeDto.withLatest(live: List<Double?>?): ServerRiverGaugeDto {
            val measuredAt = live?.getOrNull(0)?.toLong() ?: return this
            val flow = live.getOrNull(1) ?: return this
            return if (at != null && at >= measuredAt) this else copy(q = flow, at = measuredAt, q24h = live.getOrNull(2))
        }

        /** [canyon]'s days from today on (null when none is left), current or from an earlier file. */
        internal fun toDomain(
            file: ServerPredictionsDto,
            canyon: ServerCanyonPredictionDto,
            reliability: DebitPredictionReliability?,
            now: Instant,
            rivers: Map<String, List<Double?>> = emptyMap(),
        ): CanyonDebitPredictions? {
            val computedAt = Instant.ofEpochSecond(file.computedAt)
            val today = now.atZone(zoneOf(canyon.tz)).toLocalDate()
            val days = canyon.allDays().map { dailyPrediction(it, today) }.filterNot { it.date.isBefore(today) }
            if (days.isEmpty()) return null
            // The file's first day is the day its inputs (basis) were read for.
            val firstDay = canyon.days.firstOrNull()?.get(0)?.jsonPrimitive?.content?.let(LocalDate::parse)
            val current = firstDay == today && Duration.between(computedAt, now) < MAX_AGE
            return CanyonDebitPredictions(
                timezone = canyon.tz,
                ordinalCutpoints = file.ordinalCutpoints,
                predictions = days,
                computedAt = computedAt,
                isFromCache = !current,
                basis = firstDay?.takeIf { it == today }?.let { basisOf(canyon.basis, it) },
                reliability = reliability,
                measuredFlow = canyon.shownGauge()?.let { measuredFlowOf(it.withLatest(rivers[it.code]), computedAt, now) },
            )
        }

        /**
         * The gauge of the file (computed at [computedAt]): its latest measure dropped once older
         * than [MEASURE_MAX_AGE], yesterday's mean once the file is from an earlier (UTC) day.
         * Null for a source this app cannot credit.
         */
        internal fun measuredFlowOf(gauge: ServerRiverGaugeDto, computedAt: Instant, now: Instant): MeasuredRiverFlow? {
            val source = gaugeSourceOf(gauge.source) ?: return null
            val measuredAt = gauge.at?.let(Instant::ofEpochSecond)?.takeIf { Duration.between(it, now) < MEASURE_MAX_AGE }
            val flow = gauge.q?.takeIf { measuredAt != null && it.isFinite() && it >= 0.0 }
            val sameDay = computedAt.atZone(ZoneOffset.UTC).toLocalDate() == now.atZone(ZoneOffset.UTC).toLocalDate()
            val yesterday = gauge.qYesterday?.takeIf { sameDay && it.isFinite() && it >= 0.0 }
            if (flow == null && yesterday == null) return null
            return MeasuredRiverFlow(
                source = source,
                stationName = gauge.name,
                river = gauge.river?.takeIf { it.isNotBlank() },
                isUpstream = gauge.kind == "upstream",
                kmDownstream = gauge.km?.takeIf { gauge.kind == "downstream" },
                isNeighbour = gauge.kind == "neighbour",
                neighbourKm = gauge.km?.takeIf { gauge.kind == "neighbour" },
                flowM3s = flow,
                measuredAt = measuredAt.takeIf { flow != null },
                flow24hBeforeM3s = gauge.q24h.takeIf { flow != null },
                yesterdayMeanM3s = yesterday,
                zones = zonesOf(gauge.zones),
                history = historyOf(gauge),
                usual = usualOf(gauge.usual),
                reports = gauge.reports.mapNotNull(::reportOf).sortedByDescending { it.date },
            )
        }

        private fun usualOf(values: List<Double>): UsualFlows? {
            if (values.size != USUAL_VALUES || values.any { !it.isFinite() || it < 0.0 } || values != values.sorted()) return null
            return UsualFlows(values[0], values[1], values[2], values[3])
        }

        /** `[epoch day, level, m³/s]`, null for a row this app cannot read. */
        private fun reportOf(row: JsonArray): GaugeReport? {
            val day = (row.getOrNull(0) as? JsonPrimitive)?.longOrNull ?: return null
            val name = (row.getOrNull(1) as? JsonPrimitive)?.contentOrNull
            val level = ORDINAL_DEBIT_LEVELS.firstOrNull { it.name == name } ?: return null
            val flow = (row.getOrNull(2) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
            return GaugeReport(LocalDate.ofEpochDay(day), level, flow)
        }

        private fun zonesOf(zones: List<ServerFlowZoneDto>): List<FlowZone> = zones.mapNotNull { zone ->
            val low = ORDINAL_DEBIT_LEVELS.firstOrNull { it.name == zone.low } ?: return@mapNotNull null
            val high = ORDINAL_DEBIT_LEVELS.firstOrNull { it.name == zone.high } ?: return@mapNotNull null
            if (!zone.from.isFinite() || zone.from < 0.0) return@mapNotNull null
            FlowZone(low, high, zone.from, zone.to?.takeIf { it.isFinite() && it >= zone.from })
        }.sortedBy { it.fromM3s }

        private fun historyOf(gauge: ServerRiverGaugeDto): List<DailyFlow> {
            val first = gauge.historyFrom ?: return emptyList()
            return gauge.history.mapIndexedNotNull { offset, value ->
                value?.takeIf { it.isFinite() && it >= 0.0 }?.let { DailyFlow(LocalDate.ofEpochDay(first + offset), it) }
            }
        }

        /** The source of a server gauge ("hubeau" when not given), null for one this app cannot credit. */
        internal fun gaugeSourceOf(source: String?): RiverGaugeSource? = when (source) {
            null, "hubeau" -> RiverGaugeSource.HUBEAU
            "saih" -> RiverGaugeSource.SAIH_EBRO
            "bafu" -> RiverGaugeSource.BAFU
            "aca" -> RiverGaugeSource.ACA
            "arpap" -> RiverGaugeSource.ARPA_PIEMONTE
            "lombardia" -> RiverGaugeSource.ARPA_LOMBARDIA
            "arso" -> RiverGaugeSource.ARSO
            "guadalquivir" -> RiverGaugeSource.SAIH_GUADALQUIVIR
            "hidrosur" -> RiverGaugeSource.HIDROSUR
            "ehyd" -> RiverGaugeSource.EHYD
            "bolzano" -> RiverGaugeSource.BOLZANO
            "vigicrues_reunion" -> RiverGaugeSource.VIGICRUES_REUNION
            else -> null
        }

        /** `[date, horizonDays, [p SEC..CRUE], rank, displayScore, highThreshold]`, its horizon counted from [today]. */
        private fun dailyPrediction(day: JsonArray, today: LocalDate): DailyDebitPrediction {
            val distribution = day[2].jsonArray.map { it.jsonPrimitive.double }
            require(distribution.size == ORDINAL_DEBIT_LEVELS.size) { "Expected ${ORDINAL_DEBIT_LEVELS.size} probabilities" }
            val rank = day[3].jsonPrimitive.int.coerceIn(0, ORDINAL_DEBIT_LEVELS.lastIndex)
            val highThreshold = day[5].jsonPrimitive.double
            val highProbability = distribution.drop(HIGH_RANK).sum()
            val level = when {
                rank >= HIGH_RANK || highProbability >= highThreshold -> PredictedDebitLevel.HIGH
                rank <= LOW_RANK -> PredictedDebitLevel.LOW
                else -> PredictedDebitLevel.MEDIUM
            }
            val date = LocalDate.parse(day[0].jsonPrimitive.content)
            return DailyDebitPrediction(
                date = date,
                horizonDays = ChronoUnit.DAYS.between(today, date).toInt(),
                level = level,
                probabilities = mapOf(
                    PredictedDebitLevel.LOW to distribution[0] + distribution[1],
                    PredictedDebitLevel.MEDIUM to distribution[2],
                    PredictedDebitLevel.HIGH to highProbability,
                ),
                highThreshold = highThreshold,
                ordinalScore = day[4].jsonPrimitive.double,
                ordinalLevel = ORDINAL_DEBIT_LEVELS[rank],
                levelProbabilities = ORDINAL_DEBIT_LEVELS.withIndex().associate { (index, value) -> value to distribution[index] },
            )
        }

        /** The inputs shown with the estimate of [date], read from its feature values (feature_spec.json names). */
        internal fun basisOf(values: Map<String, Double?>, date: LocalDate): DebitPredictionBasis {
            fun value(name: String): Double? = values[name]?.takeIf { it.isFinite() }
            val daysSinceLast = value("histDaysSinceLast")?.toLong()
            val lastLevel = value("histLastRank")?.toInt()?.let { ORDINAL_DEBIT_LEVELS.getOrNull(it) }
            return DebitPredictionBasis(
                lastReportDate = daysSinceLast?.takeIf { lastLevel != null }?.let { date.minusDays(it) },
                lastReportLevel = lastLevel.takeIf { daysSinceLast != null },
                reportsLast30Days = value("histCount30d")?.toInt() ?: 0,
                neighborReports = value("nb7Count")?.toInt() ?: 0,
                neighborAnomaly = value("nb7MeanAnom"),
                rainLast3DaysMm = value("wPrecip3d"),
                rainOnDayMm = value("wPrecipDay0"),
                rainGaugeCount = value("mfCount")?.toInt() ?: 0,
                yesterdayGaugeRainMm = value("mfAutoRain1"),
                snowWaterMm = value("hSwe"),
                snowMelt7DaysMm = value("hMelt7d"),
            )
        }

        private fun zoneOf(name: String): ZoneId = runCatching { ZoneId.of(name) }.getOrDefault(ZoneId.of("UTC"))

        private fun toDomain(check: LiveCheckDto): DebitLiveCheck? {
            val since = runCatching { LocalDate.parse(check.since) }.getOrNull() ?: return null
            return DebitLiveCheck(
                since = since,
                days = check.days,
                horizons = (check.byHorizon + check.laterByHorizon).sortedBy { it.horizon }.map {
                    DebitLiveCheckHorizon(
                        horizonDays = it.horizon,
                        reportCount = it.reports,
                        exactCount = it.exact,
                        withinOneCount = it.withinOne,
                        highReportCount = it.highReports,
                        highCaughtCount = it.highCaught,
                    )
                },
            )
        }
    }
}

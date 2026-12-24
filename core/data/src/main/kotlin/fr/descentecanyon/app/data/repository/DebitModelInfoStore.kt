package fr.descentecanyon.app.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.domain.coroutines.IoDispatcher
import fr.descentecanyon.app.domain.model.DebitPredictionDriver
import fr.descentecanyon.app.domain.model.DebitPredictionInfoSummary
import fr.descentecanyon.app.domain.model.DebitPredictionReliability
import fr.descentecanyon.app.domain.model.FlowRegulation
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the APK knows of the model the server estimates with (modele_statistique/, written by
 * scripts/debit_model/export_app_assets.py): its training facts for "Comprendre l'estimation", how
 * often it was right on each canyon over the test seasons, and the canyons whose flow a dam or an
 * intake changes (canyon_flow_regulation.json, read by hand from the sheets and reports).
 */
@Singleton
class DebitModelInfoStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val json: Json,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    private val mutex = Mutex()

    @Volatile
    private var cachedSummary: DebitPredictionInfoSummary? = null

    @Volatile
    private var cachedReliability: ReliabilityDto? = null

    @Volatile
    private var cachedRegulation: Map<Int, FlowRegulation>? = null

    suspend fun getMetricsSummary(): DebitPredictionInfoSummary {
        cachedSummary?.let { return it }
        return mutex.withLock {
            cachedSummary ?: loadJsonAsset<MetricsDto>(METRICS_ASSET_PATH).toDomain().also { cachedSummary = it }
        }
    }

    /** Walk-forward record of the estimate on [canyonId] (`canyon_reliability.json`), null below its minimum of reports. */
    suspend fun getReliability(canyonId: Int): DebitPredictionReliability? {
        val table = cachedReliability ?: mutex.withLock {
            cachedReliability ?: runCatching { loadJsonAsset<ReliabilityDto>(RELIABILITY_ASSET_PATH) }
                .getOrElse { ReliabilityDto() }
                .also { cachedReliability = it }
        }
        val (count, shownRight) = table.canyons[canyonId.toString()]?.takeIf { it.size >= 2 } ?: return null
        return DebitPredictionReliability(
            reportCount = count,
            shownRight = shownRight,
            firstYear = table.firstYear,
            lastYear = table.lastYear,
        )
    }

    /** What a dam or an intake does to the flow of [canyonId], null when none is known. */
    suspend fun getFlowRegulation(canyonId: Int): FlowRegulation? {
        val table = cachedRegulation ?: mutex.withLock {
            cachedRegulation ?: runCatching { flowRegulationTable(json, readAsset(FLOW_REGULATION_ASSET_PATH)) }
                .getOrElse { emptyMap() }
                .also { cachedRegulation = it }
        }
        return table[canyonId]
    }

    private suspend inline fun <reified T> loadJsonAsset(path: String): T = json.decodeFromString(readAsset(path))

    private suspend fun readAsset(path: String): String = withContext(ioDispatcher) {
        context.assets.open(path).bufferedReader().use { it.readText() }
    }

    private fun MetricsDto.toDomain(): DebitPredictionInfoSummary = DebitPredictionInfoSummary(
        modelName = model,
        targetMode = targetMode,
        featureCount = featureCount,
        trainRowCount = trainRowCount,
        testRowCount = testRowCount,
        canyonCount = runtimeLookupMetadata?.canyonCount ?: 0,
        regionCount = runtimeLookupMetadata?.regionCount ?: 0,
        massifCount = runtimeLookupMetadata?.massifCount ?: 0,
        topDrivers = topFeatureImportances
            .mapNotNull { feature -> feature.feature.toDriverOrNull() }
            .distinct()
            .take(5),
    )

    private fun String.toDriverOrNull(): DebitPredictionDriver? = when {
        startsWith("hist") -> DebitPredictionDriver.CANYON_HISTORY

        startsWith("nb") -> DebitPredictionDriver.NEIGHBOR_REPORTS

        startsWith("mf") -> DebitPredictionDriver.RAIN_GAUGES

        startsWith("rg") -> DebitPredictionDriver.RIVER_GAUGE

        startsWith("massif") || startsWith("region") -> DebitPredictionDriver.AREA_CONTEXT

        startsWith("wPrecip") || startsWith("hLiquid") || startsWith("hQ") || startsWith("hZQ") ||
            startsWith("hDelta") || startsWith("hSoil") -> DebitPredictionDriver.RECENT_RAIN

        startsWith("wTemp") || startsWith("hSwe") || startsWith("hSnow") || startsWith("hMelt") ->
            DebitPredictionDriver.TEMPERATURE_SNOW

        startsWith("doy") -> DebitPredictionDriver.SEASON

        startsWith("hydro") || startsWith("area") || startsWith("basin") || startsWith("fraction") ||
            this in WATERSHED_FEATURES || endsWith("Fraction") -> DebitPredictionDriver.WATERSHED

        else -> null
    }

    private companion object {
        const val METRICS_ASSET_PATH = "metrics.json"
        const val RELIABILITY_ASSET_PATH = "canyon_reliability.json"
        const val FLOW_REGULATION_ASSET_PATH = "canyon_flow_regulation.json"

        /** Watershed descriptors whose name says nothing of it (feature_spec.json). */
        val WATERSHED_FEATURES = setOf(
            "karstIndicator",
            "timeOfConcentrationKirpichMin",
            "runoffPotentialIndex",
            "meanSlopeDeg",
            "drainageDensityKmPerKm2",
        )
    }
}

@Serializable
private data class MetricsDto(
    val model: String,
    val targetMode: String,
    val featureCount: Int,
    val trainRowCount: Int,
    val testRowCount: Int,
    val topFeatureImportances: List<FeatureImportanceDto> = emptyList(),
    val runtimeLookupMetadata: RuntimeLookupMetadataDto? = null,
)

@Serializable
private data class FeatureImportanceDto(val feature: String)

@Serializable
private data class RuntimeLookupMetadataDto(val regionCount: Int, val massifCount: Int, val canyonCount: Int)

/** `canyon_reliability.json` (export_app_assets.py): canyon id -> [reports, shown right]. */
@Serializable
private data class ReliabilityDto(val firstYear: Int = 0, val lastYear: Int = 0, val canyons: Map<String, List<Int>> = emptyMap())

/** `canyon_flow_regulation.json`: canyon id -> FlowRegulation name. */
@Serializable
private data class FlowRegulationDto(val canyons: Map<String, String> = emptyMap())

/** The canyons of `canyon_flow_regulation.json` [payload] (an unknown id or kind is skipped). */
internal fun flowRegulationTable(json: Json, payload: String): Map<Int, FlowRegulation> =
    json.decodeFromString<FlowRegulationDto>(payload).canyons.mapNotNull { (id, kind) ->
        val canyonId = id.toIntOrNull() ?: return@mapNotNull null
        val regulation = FlowRegulation.entries.firstOrNull { it.name == kind } ?: return@mapNotNull null
        canyonId to regulation
    }.toMap()

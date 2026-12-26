package fr.descentecanyon.app.data.remote.backend

import kotlinx.serialization.Serializable

/** `v1/manifest.json`: the base64 payload and its ECDSA P-256 signature (see server/dcserver/manifest.py). */
@Serializable
data class ManifestEnvelopeDto(val format: Int, val keyId: String? = null, val payload: String, val signature: String)

@Serializable
data class ManifestPayloadDto(
    val schema: Int,
    val sequence: Long,
    val generatedAt: String? = null,
    val minVersionCode: Int = 0,
    val features: Map<String, Boolean> = emptyMap(),
    val messages: List<ManifestMessageDto> = emptyList(),
    val catalogs: List<ManifestCatalogDto> = emptyList(),
    val catalogIndex: ManifestFileDto? = null,
    val predictions: ManifestFileDto? = null,
    /** The latest flows of the river gauges ([LiveRiversDto]), published every hour. */
    val rivers: ManifestFileDto? = null,
    /** Météo-France's vigilance bulletin ([VigilanceFileDto]), published when a new one is issued. */
    val vigilance: ManifestFileDto? = null,
)

/** A published file of the manifest (catalog index, predictions): its path under v1/ and its SHA-256. */
@Serializable
data class ManifestFileDto(
    val path: String,
    val sha256: String,
    val size: Long,
    val dataVersion: String? = null,
    val schemaVersion: Int? = null,
    val identityHash: String? = null,
)

/** The catalog index (scripts/app/catalog_bundles.py, server catalog job): hash and reading time of every canyon. */
@Serializable
data class CatalogIndexDto(
    val bundleSchema: Int,
    val schemaVersion: Int,
    val identityHash: String,
    val dataVersion: String,
    val bundlePath: String,
    /** Canyon id -> [hash, reading time in ms]. */
    val canyons: Map<String, List<kotlinx.serialization.json.JsonPrimitive>>,
    val shared: Map<String, SharedTableDto> = emptyMap(),
)

@Serializable
data class SharedTableDto(val hash: String, val path: String)

@Serializable
data class ManifestMessageDto(
    val id: String,
    val level: String,
    val minVersionCode: Int = 0,
    val maxVersionCode: Int? = null,
    val until: String? = null,
    val text: Map<String, String> = emptyMap(),
    val link: String? = null,
)

@Serializable
data class ManifestCatalogDto(
    val schemaVersion: Int,
    val identityHash: String,
    val dataVersion: String,
    val path: String,
    val sha256: String,
    val size: Long,
    val uncompressedSize: Long,
    val canyonCount: Int,
)

@Serializable
data class TrackListDto(val canyonId: Int, val tracks: List<TrackDto> = emptyList())

@Serializable
data class TrackDto(
    val id: String,
    val canyonId: Int,
    val role: String,
    val createdAt: String,
    val recordedMonth: String? = null,
    val lengthM: Int,
    val ascentM: Int? = null,
    val descentM: Int? = null,
    val pointCount: Int = 0,
    /** [min longitude, min latitude, max longitude, max latitude]. */
    val bbox: List<Double>,
    /** Segments of [longitude, latitude(, elevation)] coordinates. */
    val geometry: List<List<List<Double>>>,
    val up: Int = 0,
    val down: Int = 0,
    val standing: String,
    val score: Double = 0.0,
    val isReference: Boolean = false,
)

@Serializable
data class BackendErrorDto(val error: String, val field: String? = null)

/** A sheet proposed to the server: the fields of a sheet of the site, blank ones left out. */
@Serializable
data class CanyonSheetDto(
    val nom: String? = null,
    val nomComplet: String? = null,
    val pays: String? = null,
    val region: String? = null,
    val departement: String? = null,
    val commune: String? = null,
    val massif: String? = null,
    val bassin: String? = null,
    val coursEau: String? = null,
    val cotation: String? = null,
    val altitudeDepart: Int? = null,
    val denivele: Int? = null,
    val longueur: Int? = null,
    val cascadeMax: Int? = null,
    val cordeMin: Int? = null,
    val tempsApproche: String? = null,
    val tempsDescente: String? = null,
    val tempsRetour: String? = null,
    val navette: String? = null,
    val accesAval: String? = null,
    val accesAmont: String? = null,
    val approche: String? = null,
    val descente: String? = null,
    val retour: String? = null,
    val engagement: String? = null,
    val periode: String? = null,
    val geologie: String? = null,
    val historique: String? = null,
    val remarques: String? = null,
    val isForbidden: Boolean? = null,
    val points: List<SheetPointDto> = emptyList(),
)

@Serializable
data class SheetPointDto(val type: String, val latitude: Double, val longitude: Double, val title: String? = null)

/** No default on [kind] nor [licence]: the shared Json leaves default values out of what it writes. */
@Serializable
data class ProposalRequestDto(val kind: String, val canyonId: Int? = null, val content: CanyonSheetDto, val licence: String)

@Serializable
data class ProposalDto(
    val id: String,
    val kind: String,
    val canyonId: Int? = null,
    val name: String = "",
    val status: String,
    val createdAt: String,
    val decidedAt: String? = null,
    val reason: String? = null,
    val note: String? = null,
)

@Serializable
data class ProposalListDto(val proposals: List<ProposalDto> = emptyList())

/** No default on [kind] nor [text]: the shared Json leaves default values out of what it writes. */
@Serializable
data class FeedbackRequestDto(
    val kind: String,
    val text: String,
    val technical: FeedbackTechnicalDto? = null,
    val contact: FeedbackContactDto? = null,
)

@Serializable
data class FeedbackTechnicalDto(
    val appVersion: String,
    val versionCode: Long,
    val android: String,
    val device: String,
    val language: String,
)

@Serializable
data class FeedbackContactDto(val username: String, val email: String? = null)

@Serializable
data class FeedbackDto(
    val id: String,
    val kind: String,
    val text: String,
    val status: String,
    val createdAt: String,
    val updatedAt: String? = null,
    val reply: String? = null,
    val repliedAt: String? = null,
)

@Serializable
data class FeedbackListDto(val feedback: List<FeedbackDto> = emptyList())

@Serializable
data class VoteRequestDto(val value: Int)

/**
 * The debit estimates of every canyon computed by the server (server/dcserver/predictions/job.py),
 * gzipped JSON referenced by the manifest's `predictions` entry.
 */
@Serializable
data class ServerPredictionsDto(
    val schema: Int,
    /** Epoch second of the full run (a later reports run keeps it: the weather is that run's). */
    val computedAt: Long,
    val ordinalCutpoints: List<Double> = emptyList(),
    val liveCheck: LiveCheckDto? = null,
    val canyons: Map<String, ServerCanyonPredictionDto> = emptyMap(),
)

@Serializable
data class ServerCanyonPredictionDto(
    val tz: String,
    /** Epoch day of the last report the server knew before today, null without any. */
    val last: Long? = null,
    /** J0 feature values shown with the estimate (feature_spec.json names). */
    val basis: Map<String, Double?> = emptyMap(),
    /** `[date, horizonDays, [p SEC..CRUE], rank, displayScore, highThreshold]` per day. */
    val days: List<kotlinx.serialization.json.JsonArray> = emptyList(),
    /** The days after [days] (three and four days ahead), written alike: apps up to 3.7.1 would misname them. */
    val later: List<kotlinx.serialization.json.JsonArray> = emptyList(),
    /** The Hub'Eau gauge on the canyon's river, when one is shown for it. */
    val gauge: ServerRiverGaugeDto? = null,
    /** A gauge of another source (SAIH Ebro), apart from [gauge]: apps up to 3.4.12 credit Hub'Eau for [gauge]. */
    val riverGauge: ServerRiverGaugeDto? = null,
    /** A gauge of a later source (BAFU, ACA, ARPA Piemonte): apps up to 3.5.x credit SAIH Ebro or Hub'Eau for [riverGauge]. */
    val flowGauge: ServerRiverGaugeDto? = null,
    /** A neighbouring river or a later source: apps up to 3.6.0 would present it wrongly under the other fields. */
    val nearGauge: ServerRiverGaugeDto? = null,
)

/** A river gauge of a canyon (server river_gauges.RiverGauges.published), flows in m³/s. */
@Serializable
data class ServerRiverGaugeDto(
    val code: String,
    /**
     * "hubeau" (default), "saih" (SAIH Ebro), "bafu" (Swiss FOEN), "aca" (Catalan water agency), "arpap" (ARPA Piemonte),
     * "lombardia", "arso" (Slovenia), "guadalquivir", "hidrosur", "ehyd" (Austria) or "bolzano" (South Tyrol).
     */
    val source: String? = null,
    val name: String,
    val river: String? = null,
    /** "downstream", "upstream" (inside the catchment) or "neighbour" (another river whose flow follows the reports). */
    val kind: String,
    /** From the canyon's exit: along the rivers when downstream, as the crow flies for a neighbour. */
    val km: Double? = null,
    val areaRatio: Double? = null,
    /** Latest measure and its epoch second. */
    val q: Double? = null,
    val at: Long? = null,
    /** The measure 24 hours earlier. */
    val q24h: Double? = null,
    val qYesterday: Double? = null,
    /** The flows of the levels the gauge tells apart on this canyon, lowest first. */
    val zones: List<ServerFlowZoneDto> = emptyList(),
    /** Epoch day of the first value of [history]: daily means up to yesterday (UTC). */
    val historyFrom: Long? = null,
    val history: List<Double?> = emptyList(),
    /** Without zones: the flows 10, 25, 75 and 90 % of the gauge's days stay under. */
    val usual: List<Double> = emptyList(),
    /** Without zones: `[epoch day, level, m³/s]` of the canyon's latest reports and the gauge that day. */
    val reports: List<kotlinx.serialization.json.JsonArray> = emptyList(),
)

/** Levels [low] to [high] (SEC..CRUE) between [from] and [to] m³/s, [to] absent when it reaches the flood. */
@Serializable
data class ServerFlowZoneDto(val low: String, val high: String, val from: Double, val to: Double? = null)

/**
 * The latest flow of every gauge (server predictions/live_rivers.py), read again between two runs of
 * the estimates: gauge code -> `[epoch second, m³/s, m³/s 24 hours before or null]`.
 */
@Serializable
data class LiveRiversDto(val schema: Int, val gauges: Map<String, List<Double?>> = emptyMap())

@Serializable
data class LiveCheckDto(
    val days: Int,
    val since: String,
    val byHorizon: List<LiveCheckHorizonDto> = emptyList(),
    /** Three and four days ahead, apart like [ServerCanyonPredictionDto.later]. */
    val laterByHorizon: List<LiveCheckHorizonDto> = emptyList(),
)

@Serializable
data class LiveCheckHorizonDto(
    val horizon: Int,
    val reports: Int = 0,
    val exact: Int = 0,
    val withinOne: Int = 0,
    val highReports: Int = 0,
    val highCaught: Int = 0,
    val highShown: Int = 0,
    val highShownRight: Int = 0,
)

/** A shared link sent to the server: its kind (OUTING, STAY, LIST) and what it holds. */
@Serializable
data class ShareRequestDto(val kind: String, val payload: kotlinx.serialization.json.JsonElement)

/** A shared link as the server answers: [payload] only when it is read. */
@Serializable
data class ShareDto(
    val code: String,
    val kind: String,
    val version: Int,
    val url: String,
    val updatedAt: String? = null,
    val expiresAt: String? = null,
    val payload: kotlinx.serialization.json.JsonElement? = null,
)

/** The vigilance file of the manifest (server/dcserver/vigilance/job.py). Times in epoch seconds. */
@Serializable
data class VigilanceFileDto(
    val schema: Int,
    val issuedAt: Long,
    val from: Long,
    val until: Long,
    /** By department code. */
    val departments: Map<String, VigilanceDepartmentDto> = emptyMap(),
    /** Canyon id -> codes of the departments its catchment reaches. */
    val canyons: Map<String, List<String>> = emptyMap(),
)

/** [warnings]: `[phenomenon, level, from, until]`, empty when green, null when the bulletin does not cover the department. */
@Serializable
data class VigilanceDepartmentDto(
    val name: String,
    val url: String,
    val warnings: List<List<kotlinx.serialization.json.JsonPrimitive>>? = null,
)

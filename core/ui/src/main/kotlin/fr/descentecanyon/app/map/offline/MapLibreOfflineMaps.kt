package fr.descentecanyon.app.map.offline

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.domain.model.OfflineMapArea
import fr.descentecanyon.app.domain.repository.AppServerRepository
import fr.descentecanyon.app.domain.repository.CanyonRepository
import fr.descentecanyon.app.domain.repository.OfflineMapRepository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.cos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/**
 * [OfflineMapRepository] on MapLibre's offline regions: one region per canyon, of the bounds of its
 * points widened by [MARGIN_KM], zooms [MIN_ZOOM]-[MAX_ZOOM] of the topo style (base, detail, relief,
 * contours, extras). MapLibre downloads while the app runs and resumes with the network; the regions
 * left incomplete start again the first time the areas are read.
 */
@Singleton
class MapLibreOfflineMaps @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appServerRepository: AppServerRepository,
    private val canyonRepository: CanyonRepository,
) : OfflineMapRepository {

    private class Tracked(val region: OfflineRegion, val metadata: AreaMetadata, val status: AreaStatus)

    private val tracked = MutableStateFlow<Map<Int, Tracked>>(emptyMap())
    private val mutex = Mutex()
    private var loaded = false

    // MapLibre is set up by the app at start, not by a test application: as MapLibreView does, first.
    private val manager: OfflineManager
        get() {
            MapLibre.getInstance(context)
            return OfflineManager.getInstance(context)
        }

    /**
     * Style the regions are downloaded with: the server's `/tiles/offline-style.json` (the sources of
     * the topo style, no layer), next to the tiles the APK's style names. MapLibre fetches a region's
     * style over HTTP only, and stores the tiles under their addresses, which the APK's style uses.
     */
    private val downloadStyleUrl: String? by lazy {
        runCatching {
            val style = context.assets.open(MAP_TOPO_STYLE_ASSET).bufferedReader().use { it.readText() }
            val template = JSONObject(style).getJSONObject("sources").getJSONObject("base").getJSONArray("tiles").getString(0)
            downloadStyleUrlFor(template)
        }.getOrNull()
    }

    override fun observeAvailable(): Flow<Boolean> = appServerRepository.observeState().map { it.mapTilesAvailable }.distinctUntilChanged()

    override fun observeAreas(): Flow<List<OfflineMapArea>> = tracked
        .onStart { ensureLoaded() }
        .map { regions -> regions.values.map { it.toArea() }.sortedBy { it.name.lowercase() } }
        .distinctUntilChanged()

    override suspend fun saveCanyon(canyonId: Int): Result<Unit> = runCatchingIo {
        ensureLoaded()
        mutex.withLock {
            val existing = tracked.value[canyonId]
            if (existing == null) {
                create(canyonId, forOuting = false)
            } else {
                if (existing.metadata.forOuting) updateMetadata(existing, existing.metadata.copy(forOuting = false))
                if (!existing.status.complete) start(canyonId, existing.region)
            }
        }
    }

    override suspend fun syncOutingCanyons(canyonIds: Set<Int>) {
        if (!appServerRepository.observeState().first().mapTilesAvailable) return
        ensureLoaded()
        mutex.withLock {
            for (canyonId in canyonIds - tracked.value.keys) {
                // A canyon without points or a failed creation is tried again at the next change.
                runCatchingIo { create(canyonId, forOuting = true) }
            }
            for ((canyonId, area) in tracked.value) {
                if (area.metadata.forOuting && canyonId !in canyonIds) remove(canyonId, area.region)
            }
        }
    }

    override suspend fun delete(canyonId: Int) {
        ensureLoaded()
        mutex.withLock {
            tracked.value[canyonId]?.let { remove(canyonId, it.region) }
        }
    }

    /** Reads the regions once (again after a failure: the areas then show as none until it works). */
    private suspend fun ensureLoaded() {
        mutex.withLock {
            if (loaded) return
            val regions = try {
                listRegions()
            } catch (e: IOException) {
                return
            }
            for (region in regions) {
                val metadata = AreaMetadata.decode(region.metadata) ?: continue
                val status = statusOf(region)
                tracked.update { it + (metadata.canyonId to Tracked(region, metadata, status)) }
                if (!status.complete) start(metadata.canyonId, region)
            }
            loaded = true
        }
    }

    private suspend fun listRegions(): List<OfflineRegion> = onMain {
        suspendCancellableCoroutine { continuation ->
            manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) = continuation.resume(offlineRegions.orEmpty().toList())

                override fun onError(error: String) = continuation.resumeWithException(IOException(error))
            })
        }
    }

    private suspend fun create(canyonId: Int, forOuting: Boolean) {
        val detail = canyonRepository.getCanyonPreview(canyonId).getOrThrow()
        val points = detail.geoPoints.map { it.latitude to it.longitude }
        val bounds = areaBounds(points) ?: throw IOException("canyon $canyonId has no point")
        val metadata = AreaMetadata(canyonId, detail.canyon.nom, forOuting)
        val styleUrl = downloadStyleUrl ?: throw IOException("the map tiles are not served over https")
        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
            MIN_ZOOM,
            MAX_ZOOM,
            context.resources.displayMetrics.density,
            false,
        )
        val region = onMain {
            suspendCancellableCoroutine { continuation ->
                manager.createOfflineRegion(
                    definition,
                    metadata.encode(),
                    object : OfflineManager.CreateOfflineRegionCallback {
                        override fun onCreate(offlineRegion: OfflineRegion) = continuation.resume(offlineRegion)

                        override fun onError(error: String) = continuation.resumeWithException(IOException(error))
                    },
                )
            }
        }
        tracked.update { it + (canyonId to Tracked(region, metadata, AreaStatus())) }
        start(canyonId, region)
    }

    private suspend fun start(canyonId: Int, region: OfflineRegion) = onMain {
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                val next = status.toAreaStatus()
                setStatus(canyonId) { next }
                if (status.isComplete) region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }

            override fun onError(error: OfflineRegionError) {
                setStatus(canyonId) { it.copy(failed = true) }
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) = Unit
        })
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    private fun setStatus(canyonId: Int, change: (AreaStatus) -> AreaStatus) {
        tracked.update { regions ->
            val area = regions[canyonId] ?: return@update regions
            regions + (canyonId to Tracked(area.region, area.metadata, change(area.status)))
        }
    }

    private suspend fun remove(canyonId: Int, region: OfflineRegion) {
        onMain {
            region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            suspendCancellableCoroutine { continuation ->
                region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = continuation.resume(Unit)

                    override fun onError(error: String) = continuation.resumeWithException(IOException(error))
                })
            }
        }
        tracked.update { it - canyonId }
    }

    private suspend fun updateMetadata(area: Tracked, metadata: AreaMetadata) {
        onMain {
            suspendCancellableCoroutine { continuation ->
                area.region.updateMetadata(
                    metadata.encode(),
                    object : OfflineRegion.OfflineRegionUpdateMetadataCallback {
                        override fun onUpdate(metadata: ByteArray) = continuation.resume(Unit)

                        override fun onError(error: String) = continuation.resumeWithException(IOException(error))
                    },
                )
            }
        }
        tracked.update { it + (metadata.canyonId to Tracked(area.region, metadata, area.status)) }
    }

    private suspend fun statusOf(region: OfflineRegion): AreaStatus = onMain {
        suspendCancellableCoroutine { continuation ->
            region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                override fun onStatus(status: OfflineRegionStatus?) = continuation.resume(status?.toAreaStatus() ?: AreaStatus())

                override fun onError(error: String?) = continuation.resume(AreaStatus(failed = true))
            })
        }
    }

    private fun Tracked.toArea() = OfflineMapArea(
        canyonId = metadata.canyonId,
        name = metadata.name,
        forOuting = metadata.forOuting,
        sizeBytes = status.sizeBytes,
        progress = status.progress,
        complete = status.complete,
        failed = status.failed && !status.complete,
    )

    private suspend fun <T> onMain(block: suspend () -> T): T = withContext(Dispatchers.Main.immediate) { block() }

    private suspend fun runCatchingIo(block: suspend () -> Unit): Result<Unit> = try {
        block()
        Result.success(Unit)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        /** Around the canyon's points: the approach, the way back and the escape routes. */
        const val MARGIN_KM = 3.0
        const val MIN_ZOOM = 8.0

        /** The detail tiles stop at 15; MapLibre draws the closer zooms from them, offline too. */
        const val MAX_ZOOM = 15.0

        private const val MAP_TOPO_STYLE_ASSET = "map/topo_style.json"

        /** The download style next to a tile address of the topo style ("https://host/tiles/base/{z}/{x}/{y}.pbf"). */
        fun downloadStyleUrlFor(baseTileTemplate: String): String? {
            val root = baseTileTemplate.substringBefore("/base/{z}", missingDelimiterValue = "")
            return "$root/offline-style.json".takeIf { root.startsWith("https://") }
        }

        /** South, west, north, east of the points widened by [MARGIN_KM]; null without a point. */
        fun areaBounds(points: List<Pair<Double, Double>>): AreaBounds? {
            if (points.isEmpty()) return null
            val south = points.minOf { it.first }
            val north = points.maxOf { it.first }
            val west = points.minOf { it.second }
            val east = points.maxOf { it.second }
            val dLat = MARGIN_KM / KM_PER_DEGREE
            val dLon = MARGIN_KM / (KM_PER_DEGREE * cos(Math.toRadians((south + north) / 2)).coerceAtLeast(0.01))
            return AreaBounds(
                south = (south - dLat).coerceAtLeast(-85.0),
                west = (west - dLon).coerceAtLeast(-180.0),
                north = (north + dLat).coerceAtMost(85.0),
                east = (east + dLon).coerceAtMost(180.0),
            )
        }

        private const val KM_PER_DEGREE = 111.32
    }
}

data class AreaBounds(val south: Double, val west: Double, val north: Double, val east: Double)

internal data class AreaStatus(
    val sizeBytes: Long = 0,
    val progress: Float = 0f,
    val complete: Boolean = false,
    val failed: Boolean = false,
)

private fun OfflineRegionStatus.toAreaStatus() = AreaStatus(
    sizeBytes = completedResourceSize,
    progress = if (requiredResourceCount > 0) (completedResourceCount.toFloat() / requiredResourceCount).coerceIn(0f, 1f) else 0f,
    complete = isComplete,
)

/** What a region stands for, in its MapLibre metadata: "dc1;<canyon id>;<o for an outing, m asked for>;<name>". */
internal data class AreaMetadata(val canyonId: Int, val name: String, val forOuting: Boolean) {
    fun encode(): ByteArray = "$PREFIX;$canyonId;${if (forOuting) "o" else "m"};$name".toByteArray(Charsets.UTF_8)

    companion object {
        private const val PREFIX = "dc1"

        fun decode(bytes: ByteArray?): AreaMetadata? {
            val parts = bytes?.toString(Charsets.UTF_8)?.split(";", limit = 4) ?: return null
            if (parts.size != 4 || parts[0] != PREFIX) return null
            val canyonId = parts[1].toIntOrNull() ?: return null
            if (parts[2] != "o" && parts[2] != "m") return null
            return AreaMetadata(canyonId, parts[3], forOuting = parts[2] == "o")
        }
    }
}

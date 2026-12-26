package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.data.AppBuildInfo
import fr.descentecanyon.app.data.BackendConfig
import fr.descentecanyon.app.data.local.catalog.CatalogDownloader
import fr.descentecanyon.app.data.local.catalog.CatalogInstaller
import fr.descentecanyon.app.data.local.catalog.CatalogSync
import fr.descentecanyon.app.data.local.catalog.CatalogUpdateStore
import fr.descentecanyon.app.data.local.catalog.toInstantOrNull
import fr.descentecanyon.app.data.local.user.dao.KeyValueDao
import fr.descentecanyon.app.data.local.user.entity.KeyValueEntity
import fr.descentecanyon.app.data.remote.backend.BackendClient
import fr.descentecanyon.app.data.remote.backend.ManifestFileDto
import fr.descentecanyon.app.data.remote.backend.ManifestMessageDto
import fr.descentecanyon.app.data.remote.backend.ManifestPayloadDto
import fr.descentecanyon.app.data.remote.backend.ManifestVerifier
import fr.descentecanyon.app.data.util.sha256Hex
import fr.descentecanyon.app.domain.error.suspendRunCatching
import fr.descentecanyon.app.domain.model.AppServerState
import fr.descentecanyon.app.domain.model.CatalogSource
import fr.descentecanyon.app.domain.model.CatalogStatus
import fr.descentecanyon.app.domain.model.ServerFeatures
import fr.descentecanyon.app.domain.model.ServerMessage
import fr.descentecanyon.app.domain.model.ServerMessageLevel
import fr.descentecanyon.app.domain.repository.AppServerRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Plans the work that must outlive the screen: the download of a newer catalog (WorkManager). */
interface CatalogUpdateScheduler {
    fun scheduleDownload(allowMobileData: Boolean)

    fun cancelDownload()
}

@Singleton
class AppServerRepositoryImpl @Inject constructor(
    private val config: BackendConfig,
    private val buildInfo: AppBuildInfo,
    private val client: BackendClient,
    private val keyValueDao: KeyValueDao,
    private val json: Json,
    private val clock: Clock,
    private val catalogInstaller: CatalogInstaller,
    private val catalogUpdates: CatalogUpdateStore,
    private val catalogDownloader: CatalogDownloader,
    private val catalogSync: CatalogSync,
    private val scheduler: CatalogUpdateScheduler,
    private val predictionStore: ServerPredictionStore,
    private val vigilanceStore: VigilanceStore,
) : AppServerRepository {

    private val verifier by lazy { ManifestVerifier(config.publicKeys, json) }

    /** One manifest check at a time: the lists and the canyon page may all ask for fresh estimates. */
    private val refreshMutex = Mutex()

    override fun observeState(): Flow<AppServerState> = combine(
        observe(KEY_SETTINGS, StoredSettings.serializer()).map { it ?: StoredSettings() },
        observe(KEY_MANIFEST, StoredManifest.serializer()),
        catalogUpdates.snapshot,
    ) { settings, stored, snapshot ->
        val payload = stored?.payload
        AppServerState(
            isConfigured = config.isConfigured,
            isEnabled = settings.enabled,
            catalogOnMobileData = settings.catalogOnMobileData,
            lastCheckedAt = stored?.checkedAtMs?.let(Instant::ofEpochMilli),
            lastCheckFailed = stored?.failed == true,
            updateRequired = payload != null && buildInfo.versionCode < payload.minVersionCode,
            messages = payload?.messages.orEmpty().filter { isShown(it) && it.id !in settings.dismissedMessages }.map { it.toDomain() },
            features = ServerFeatures(
                communityTracks = payload?.features?.get(FEATURE_TRACKS) ?: true,
                catalogUpdates = payload?.features?.get(FEATURE_CATALOG) ?: true,
                canyonProposals = payload?.features?.get(FEATURE_PROPOSALS) ?: true,
                // A server without the idea box does not name it: no entry that would fail.
                feedback = payload?.features?.get(FEATURE_FEEDBACK) ?: false,
                // A server older than the shared links does not name them: none until it does.
                shares = payload?.features?.get(FEATURE_SHARES) ?: false,
                // Switched on by the server's tile job once every tile set is built.
                mapTiles = payload?.features?.get(FEATURE_MAP_TILES) ?: false,
            ),
            catalog = CatalogStatus(
                source = if (snapshot.installedServerVersion != null) CatalogSource.SERVER else CatalogSource.APP,
                dataVersion = snapshot.installedServerVersion ?: catalogInstaller.embeddedVersion.takeIf { it != Instant.EPOCH },
                pendingDataVersion = snapshot.staged?.dataVersion,
            ),
        )
    }.distinctUntilChanged()

    override suspend fun refreshIfOlderThan(maxAge: Duration): Result<Unit> {
        if (!config.isConfigured) return Result.success(Unit)
        return refreshMutex.withLock {
            val stored = load(KEY_MANIFEST, StoredManifest.serializer())
            // After a failure (a moment without network), the wait before the next try is short.
            val wait = if (stored?.failed == true || stored?.incomplete == true) minOf(maxAge, FAILED_RETRY_AFTER) else maxAge
            if (isRecent(stored?.checkedAtMs, wait)) Result.success(Unit) else refreshNow()
        }
    }

    private fun isRecent(checkedAtMs: Long?, maxAge: Duration): Boolean =
        checkedAtMs != null && clock.millis() - checkedAtMs < maxAge.toMillis()

    override suspend fun refreshLiveIfOlderThan(maxAge: Duration): Result<Unit> {
        if (!config.isConfigured) return Result.success(Unit)
        return refreshMutex.withLock {
            val settings = load(KEY_SETTINGS, StoredSettings.serializer()) ?: StoredSettings()
            val previous = load(KEY_MANIFEST, StoredManifest.serializer())
            val askedAt = listOfNotNull(previous?.riversAskedAtMs, previous?.checkedAtMs).maxOrNull()
            if (!settings.enabled || isRecent(askedAt, maxAge)) return@withLock Result.success(Unit)
            suspendRunCatching {
                // Noted first: without network, the next page does not wait for it again.
                save(KEY_MANIFEST, StoredManifest.serializer(), (previous ?: StoredManifest()).copy(riversAskedAtMs = clock.millis()))
                val received = verifier.verify(client.fetchManifest())
                if (received.sequence >= (previous?.payload?.sequence ?: 0)) {
                    // One failing does not keep the other from being read.
                    val vigilance = suspendRunCatching { updateVigilance(received) }
                    if (received.features[FEATURE_PREDICTIONS] != false) updateRivers(received)
                    vigilance.getOrThrow()
                }
            }
        }
    }

    override suspend fun refresh(): Result<Unit> = refreshMutex.withLock { refreshNow() }

    private suspend fun refreshNow(): Result<Unit> {
        if (!config.isConfigured) return Result.success(Unit)
        val settings = load(KEY_SETTINGS, StoredSettings.serializer()) ?: StoredSettings()
        if (!settings.enabled) return Result.success(Unit)
        val previous = load(KEY_MANIFEST, StoredManifest.serializer())
        return suspendRunCatching {
            val received = verifier.verify(client.fetchManifest())
            // A replayed older manifest is ignored: it could revive a message or a switch.
            val accepted = previous?.payload?.takeIf { it.sequence > received.sequence } ?: received
            save(KEY_MANIFEST, StoredManifest.serializer(), StoredManifest(accepted, clock.millis(), failed = false))
            // Before the catalog and the estimates, longer to download: it is the one that cannot wait.
            val vigilance = suspendRunCatching { updateVigilance(accepted) }
            if (accepted.features[FEATURE_CATALOG] != false) updateCatalog(accepted, settings)
            var isComplete = vigilance.isSuccess
            if (accepted.features[FEATURE_PREDICTIONS] != false) {
                // The estimates are a bonus: a failed download keeps the previous ones, and is tried again soon.
                val estimates = suspendRunCatching { updatePredictions(accepted) }
                val rivers = suspendRunCatching { updateRivers(accepted) }
                isComplete = isComplete && estimates.isSuccess && rivers.isSuccess
            } else {
                predictionStore.clear()
            }
            if (!isComplete) save(KEY_MANIFEST, StoredManifest.serializer(), StoredManifest(accepted, clock.millis(), incomplete = true))
            Unit
        }.onFailure {
            save(
                KEY_MANIFEST,
                StoredManifest.serializer(),
                (previous ?: StoredManifest()).copy(checkedAtMs = clock.millis(), failed = true),
            )
        }
    }

    /**
     * Applies the changed canyons at once (small bundles, any network); the whole catalog is
     * downloaded (Wi-Fi unless allowed) only when the app is too far behind or has no hashes. A
     * failed attempt waits for the next check rather than falling back on the big download.
     */
    private suspend fun updateCatalog(payload: ManifestPayloadDto, settings: StoredSettings) {
        val outcome =
            payload.catalogIndex?.let { entry -> catalogSync.sync(entry).getOrNull() ?: return } ?: CatalogSync.Outcome.NotAvailable
        val needsWhole = outcome == CatalogSync.Outcome.NeedsWholeCatalog || outcome == CatalogSync.Outcome.NotAvailable
        if (needsWhole && catalogDownloader.pick(payload.catalogs) != null) {
            scheduler.scheduleDownload(allowMobileData = settings.catalogOnMobileData)
        }
    }

    /** Downloads the debit estimates the manifest announces when they differ from the ones kept (about 300 KB). */
    private suspend fun updatePredictions(payload: ManifestPayloadDto) {
        val entry = payload.predictions ?: return
        if (entry.schemaVersion != ServerPredictionStore.SCHEMA || entry.sha256 == predictionStore.installedSha256()) return
        predictionStore.install(fetchChecked(entry), entry.sha256)
    }

    /** Downloads the latest river flows the manifest announces when they differ from the ones kept (about 6 KB). */
    private suspend fun updateRivers(payload: ManifestPayloadDto) {
        val entry = payload.rivers ?: return
        if (entry.schemaVersion != ServerPredictionStore.RIVERS_SCHEMA || entry.sha256 == predictionStore.installedRiversSha256()) return
        predictionStore.installRivers(fetchChecked(entry), entry.sha256)
    }

    /** Downloads the vigilance bulletin the manifest announces when it differs from the one kept (about 7 KB). */
    private suspend fun updateVigilance(payload: ManifestPayloadDto) {
        val entry = payload.vigilance?.takeIf { it.schemaVersion == VigilanceStore.SCHEMA }
        when {
            // No longer published: the one kept would only grow old.
            entry == null -> vigilanceStore.clear()

            entry.sha256 != vigilanceStore.installedSha256() -> vigilanceStore.install(fetchChecked(entry), entry.sha256)
        }
    }

    private suspend fun fetchChecked(entry: ManifestFileDto): ByteArray {
        require(entry.size in 1..MAX_PREDICTIONS_BYTES) { "Unexpected size ${entry.size} of ${entry.path}" }
        val bytes = client.fetchFile(entry.path, MAX_PREDICTIONS_BYTES)
        check(bytes.size.toLong() == entry.size && sha256Hex(bytes) == entry.sha256) { "${entry.path} does not match the manifest" }
        return bytes
    }

    /** Downloads the catalog the last accepted manifest announces, when it is still newer (worker). */
    suspend fun downloadAnnouncedCatalog(): Result<Boolean> {
        if (!config.isConfigured) return Result.success(false)
        val settings = load(KEY_SETTINGS, StoredSettings.serializer()) ?: StoredSettings()
        val payload = load(KEY_MANIFEST, StoredManifest.serializer())?.payload
        if (!settings.enabled || payload == null || payload.features[FEATURE_CATALOG] == false) return Result.success(false)
        val entry = catalogDownloader.pick(payload.catalogs) ?: return Result.success(false)
        return catalogDownloader.download(entry).map {
            // Its hashes come with it, so the next updates are applied canyon by canyon.
            payload.catalogIndex?.let { index -> suspendRunCatching { catalogSync.stageHashesFor(index) } }
            true
        }
    }

    override suspend fun setEnabled(enabled: Boolean) {
        val settings = load(KEY_SETTINGS, StoredSettings.serializer()) ?: StoredSettings()
        save(KEY_SETTINGS, StoredSettings.serializer(), settings.copy(enabled = enabled))
        if (!enabled) {
            // Switched off: nothing more is downloaded or installed (an installed catalog is kept: it is only newer data).
            scheduler.cancelDownload()
            catalogUpdates.clearStaged()
            catalogUpdates.deleteLeftovers()
            predictionStore.clear()
            vigilanceStore.clear()
        }
    }

    override suspend fun setCatalogOnMobileData(enabled: Boolean) {
        val settings = load(KEY_SETTINGS, StoredSettings.serializer()) ?: StoredSettings()
        save(KEY_SETTINGS, StoredSettings.serializer(), settings.copy(catalogOnMobileData = enabled))
        val payload = load(KEY_MANIFEST, StoredManifest.serializer())?.payload
        if (settings.enabled && payload != null && catalogDownloader.pick(payload.catalogs) != null) {
            scheduler.scheduleDownload(allowMobileData = enabled)
        }
    }

    override suspend fun dismissMessage(id: String) {
        val settings = load(KEY_SETTINGS, StoredSettings.serializer()) ?: StoredSettings()
        save(KEY_SETTINGS, StoredSettings.serializer(), settings.copy(dismissedMessages = settings.dismissedMessages + id))
    }

    private fun isShown(message: ManifestMessageDto): Boolean {
        if (buildInfo.versionCode < message.minVersionCode) return false
        if (message.maxVersionCode != null && buildInfo.versionCode > message.maxVersionCode) return false
        val until = message.until?.let {
            it.toInstantOrNull()
                ?: runCatching { LocalDate.parse(it).plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
        }
        if (until != null && !clock.instant().isBefore(until)) return false
        return message.text.isNotEmpty()
    }

    private fun ManifestMessageDto.toDomain() = ServerMessage(
        id = id,
        level = if (level == "warning") ServerMessageLevel.WARNING else ServerMessageLevel.INFO,
        texts = text,
        link = link?.takeIf { it.startsWith("https://") },
    )

    private fun <T> observe(key: String, serializer: KSerializer<T>): Flow<T?> = keyValueDao.observe(key).map { decode(it, serializer) }

    private suspend fun <T> load(key: String, serializer: KSerializer<T>): T? = decode(keyValueDao.get(key), serializer)

    private suspend fun <T> save(key: String, serializer: KSerializer<T>, value: T) {
        keyValueDao.put(KeyValueEntity(key, json.encodeToString(serializer, value)))
    }

    private fun <T> decode(payload: String?, serializer: KSerializer<T>): T? =
        payload?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    @Serializable
    private data class StoredSettings(
        val enabled: Boolean = true,
        val catalogOnMobileData: Boolean = false,
        val dismissedMessages: Set<String> = emptySet(),
    )

    @Serializable
    private data class StoredManifest(
        val payload: ManifestPayloadDto? = null,
        val checkedAtMs: Long? = null,
        val failed: Boolean = false,
        /** The manifest was read, but not the estimates it announces. */
        val incomplete: Boolean = false,
        /** When the river flows and the vigilance were last asked apart from the rest. */
        val riversAskedAtMs: Long? = null,
    )

    internal companion object {
        const val KEY_SETTINGS = "app_server_settings"
        const val KEY_MANIFEST = "app_server_manifest"
        const val FEATURE_TRACKS = "communityTracks"
        const val FEATURE_CATALOG = "catalogUpdates"
        const val FEATURE_PROPOSALS = "canyonProposals"
        const val FEATURE_FEEDBACK = "feedback"
        const val FEATURE_SHARES = "shares"
        const val FEATURE_MAP_TILES = "mapTiles"
        const val FEATURE_PREDICTIONS = "serverPredictions"
        val FAILED_RETRY_AFTER: Duration = Duration.ofMinutes(5)
        const val MAX_PREDICTIONS_BYTES = 16L * 1024 * 1024
    }
}

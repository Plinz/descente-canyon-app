package fr.descentecanyon.app.data.repository

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.data.local.user.dao.KeyValueDao
import fr.descentecanyon.app.data.local.user.dao.PhotoDao
import fr.descentecanyon.app.data.local.user.entity.KeyValueEntity
import fr.descentecanyon.app.data.local.user.entity.PhotoEntity
import fr.descentecanyon.app.data.mapper.toDomain
import fr.descentecanyon.app.data.mapper.toEntity
import fr.descentecanyon.app.data.network.SiteHttpClient
import fr.descentecanyon.app.data.remote.scraper.CanyonScraper
import fr.descentecanyon.app.domain.coroutines.IoDispatcher
import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.appError
import fr.descentecanyon.app.domain.error.suspendRunCatching
import fr.descentecanyon.app.domain.model.AppCanyons
import fr.descentecanyon.app.domain.model.CanyonPhoto
import fr.descentecanyon.app.domain.repository.PhotoRepository
import java.io.File
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class PhotoRepositoryImpl @Inject constructor(
    private val photoDao: PhotoDao,
    private val keyValueDao: KeyValueDao,
    private val scraper: CanyonScraper,
    private val siteClient: SiteHttpClient,
    private val publicPhotoStorage: PublicPhotoStorage,
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val clock: Clock,
) : PhotoRepository {

    override fun observePhotos(canyonId: Int): Flow<List<CanyonPhoto>> = photoDao.observeByCanyonId(canyonId).map { photos ->
        photos.map { it.withoutLegacyLocalPath().toDomain() }
    }

    override suspend fun refreshPhotos(canyonId: Int, maxAgeMs: Long): Result<List<CanyonPhoto>> = suspendRunCatching {
        // The photos are the site's: a canyon added in the app has none.
        if (AppCanyons.isAppCanyon(canyonId)) return@suspendRunCatching emptyList()
        withContext(ioDispatcher) {
            val now = clock.millis()
            if (refreshedAt[canyonId]?.let { now - it < maxAgeMs } == true) {
                return@withContext photoDao.getByCanyonId(canyonId).map { it.withoutLegacyLocalPath().toDomain() }
            }
            val existingByUrl = photoDao.getByCanyonId(canyonId).associateBy { it.url }
            val entities = scraper.scrapeCanyonPhotos(
                canyonId = canyonId,
                timeoutMs = REFRESH_TIMEOUT_MS,
            ).getOrThrow().map { scrapedPhoto ->
                val existing = existingByUrl[scrapedPhoto.url]
                scrapedPhoto.toEntity().copy(
                    id = existing?.id ?: 0,
                    localPath = existing?.localPath?.takeIf { isReusableLocalPath(it) },
                )
            }

            photoDao.replaceForCanyon(canyonId, entities)
            refreshedAt[canyonId] = now

            entities.map { it.toDomain() }
        }
    }

    override suspend fun downloadPhoto(photoId: Long): Result<String> = suspendRunCatching {
        withContext(ioDispatcher) {
            val photo = photoDao.getById(photoId)
                ?: appError(AppError.DataUnavailable)

            photo.localPath?.takeIf { isReusableLocalPath(it) }?.let { return@withContext it }

            val extension = imageExtensionFromUrl(photo.url)
            val tempDir = File(context.cacheDir, "photo-downloads")
            tempDir.mkdirs()
            val targetFile = File(tempDir, "photo-$photoId.$extension")

            try {
                siteClient.download(url = photo.url, target = targetFile)

                val publicUri = publicPhotoStorage.saveImageFile(
                    sourceFile = targetFile,
                    displayName = publicPhotoDisplayName(photo.canyonId, photoId, extension),
                    mimeType = imageMimeType(extension),
                )
                val publicPath = publicUri.toString()
                photoDao.updateLocalPath(photoId, publicPath)
                publicPath
            } finally {
                targetFile.delete()
            }
        }
    }

    override suspend fun clearLocalPath(photoId: Long) {
        withContext(ioDispatcher) {
            photoDao.updateLocalPath(photoId, null)
        }
    }

    override suspend fun reconcileDeletedLocalPhotos(canyonId: Int) {
        withContext(ioDispatcher) {
            photoDao.getByCanyonId(canyonId).forEach { photo ->
                val localPath = photo.localPath ?: return@forEach
                if (!isReusableLocalPath(localPath)) {
                    photoDao.updateLocalPath(photo.id, null)
                }
            }
        }
    }

    override fun observeChosenHeroPhoto(canyonId: Int): Flow<String?> = keyValueDao.observe(heroPhotoKey(canyonId))

    override suspend fun setChosenHeroPhoto(canyonId: Int, url: String?) {
        if (url == null) keyValueDao.delete(heroPhotoKey(canyonId)) else keyValueDao.put(KeyValueEntity(heroPhotoKey(canyonId), url))
    }

    private fun heroPhotoKey(canyonId: Int) = "$HERO_PHOTO_KEY_PREFIX$canyonId"

    private fun PhotoEntity.withoutLegacyLocalPath(): PhotoEntity = copy(
        localPath = localPath?.takeUnless {
            isLegacyPrivatePhotoPath(context, it)
        },
    )

    private fun isReusableLocalPath(path: String): Boolean {
        if (isLegacyPrivatePhotoPath(context, path)) return false
        if (path.startsWith("content://")) {
            return isReusableMediaUri(path.toUri())
        }
        return File(path).exists()
    }

    private fun isReusableMediaUri(uri: Uri): Boolean {
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.IS_PENDING)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.IS_TRASHED)
            }
        }.toTypedArray()

        val isVisibleMedia = runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use false

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val pendingIndex = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                    if (pendingIndex >= 0 && cursor.getInt(pendingIndex) == 1) return@use false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val trashedIndex = cursor.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED)
                    if (trashedIndex >= 0 && cursor.getInt(trashedIndex) == 1) return@use false
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (!isVisibleMedia) return false

        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    /** When the photos of each canyon were last read from the site, during this run of the app. */
    private val refreshedAt = ConcurrentHashMap<Int, Long>()

    private companion object {
        const val REFRESH_TIMEOUT_MS = 15_000L

        /** `key_values` key of the photo chosen for the top of a canyon page, followed by the canyon id. */
        const val HERO_PHOTO_KEY_PREFIX = "hero_photo."
    }
}

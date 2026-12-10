package fr.descentecanyon.app.data.remote.scraper

import fr.descentecanyon.app.data.network.SiteHttpClient
import fr.descentecanyon.app.data.remote.SiteUrls
import fr.descentecanyon.app.data.remote.dto.ScrapedCanyonDetail
import fr.descentecanyon.app.data.remote.dto.ScrapedDebit
import fr.descentecanyon.app.data.remote.dto.ScrapedForumActiveTopic
import fr.descentecanyon.app.data.remote.dto.ScrapedForumCategory
import fr.descentecanyon.app.data.remote.dto.ScrapedForumUserPost
import fr.descentecanyon.app.data.remote.dto.ScrapedGeoPoint
import fr.descentecanyon.app.data.remote.dto.ScrapedPhoto
import fr.descentecanyon.app.domain.coroutines.DefaultDispatcher
import fr.descentecanyon.app.domain.error.suspendRunCatching
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jsoup.nodes.Element

/**
 * Reads canyon, debit and forum pages of descente-canyon.com. The session (when the user is
 * logged in) is attached by the site client's cookie jar. Failures are typed [AppError]s.
 */
@Singleton
class CanyonScraper @Inject constructor(
    private val siteClient: SiteHttpClient,
    @param:DefaultDispatcher private val parsingDispatcher: CoroutineDispatcher,
) {

    suspend fun scrapeCanyonPhotos(canyonId: Int, timeoutMs: Long = SiteHttpClient.DEFAULT_TIMEOUT_MS): Result<List<ScrapedPhoto>> =
        suspendRunCatching {
            val document = siteClient.get(SiteUrls.canyonPhotos(canyonId), timeoutMs).document
            parsing(parsingDispatcher) { PhotoParser.parse(document, canyonId) }
        }

    suspend fun scrapeCanyonDebits(canyonId: Int, timeoutMs: Long = SiteHttpClient.DEFAULT_TIMEOUT_MS): Result<List<ScrapedDebit>> =
        suspendRunCatching {
            val document = siteClient.get(SiteUrls.canyonDebits(canyonId), timeoutMs).document
            parsing(parsingDispatcher) { DebitParser.parseCanyonDebitsChecked(document, canyonId) }
        }

    suspend fun scrapeLatestDebits(): Result<List<ScrapedDebit>> = suspendRunCatching {
        val document = siteClient.get(SiteUrls.LATEST_DEBITS).document
        parsing(parsingDispatcher) { DebitParser.parseLatestDebitsChecked(document) }
    }

    suspend fun scrapeActiveForumTopics(): Result<List<ScrapedForumActiveTopic>> = suspendRunCatching {
        val document = siteClient.get(SiteUrls.FORUM_ACTIVE_TOPICS).document
        parsing(parsingDispatcher) { ForumParser.parseActiveTopics(document) }
    }

    suspend fun scrapeForumCategories(): Result<List<ScrapedForumCategory>> = suspendRunCatching {
        val document = siteClient.get(SiteUrls.FORUM_CATEGORIES).document
        parsing(parsingDispatcher) { ForumParser.parseCategories(document) }
    }

    /** A forum search of a member's posts, [SiteUrls.forumUserPosts] or [SiteUrls.forumUserPostsByName]. */
    suspend fun scrapeForumUserPosts(searchUrl: String): Result<List<ScrapedForumUserPost>> = suspendRunCatching {
        val document = siteClient.get(searchUrl).document
        parsing(parsingDispatcher) { ForumParser.parseUserPosts(document) }
    }

    /** Full canyon detail: summary, description (topo) and GPS points merged; the three pages load together. */
    suspend fun scrapeFullCanyonDetail(canyonId: Int): Result<ScrapedCanyonDetail> = suspendRunCatching {
        coroutineScope {
            val summaryPage = async { siteClient.get(SiteUrls.canyon(canyonId)).document }
            val descriptionPage = async { siteClient.get(SiteUrls.canyonDescription(canyonId)).document }
            // The map page is optional: a canyon without GPS points keeps the summary and topo.
            val geoPoints = async {
                suspendRunCatching {
                    val mapPage = siteClient.get(SiteUrls.canyonMap(canyonId)).document
                    parsing(parsingDispatcher) { GeoPointParser.parse(mapPage) }
                }.getOrDefault(emptyList())
            }
            val summary = summaryPage.await().let { page -> parsing(parsingDispatcher) { SummaryParser.parse(page, canyonId) } }
            val description = descriptionPage.await().let { page -> parsing(parsingDispatcher) { DescriptionParser.parse(page, canyonId) } }
            summary.withDescription(description, geoPoints.await())
        }
    }

    private fun ScrapedCanyonDetail.withDescription(description: ScrapedCanyonDetail, geoPoints: List<ScrapedGeoPoint>) = copy(
        accesAval = description.accesAval,
        accesAmont = description.accesAmont,
        approche = description.approche,
        descente = description.descente,
        retour = description.retour,
        engagement = description.engagement,
        periode = description.periode,
        geoPoints = geoPoints,
    )
}

// --- Utility extensions shared by the parsers ---

internal fun String.extractInt(): Int? = replace(Regex("[^\\d]"), "").toIntOrNull()

internal fun String.extractFloat(): Float? = replace(",", ".").replace(Regex("[^\\d.]"), "").toFloatOrNull()

internal fun Element.badgeText(pictoClass: String): String? = selectFirst("li:has(span.$pictoClass) > span.badge")?.ownText()?.trim()

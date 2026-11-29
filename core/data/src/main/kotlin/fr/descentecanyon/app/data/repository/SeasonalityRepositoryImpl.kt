package fr.descentecanyon.app.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.domain.coroutines.IoDispatcher
import fr.descentecanyon.app.domain.model.CanyonSeasonality
import fr.descentecanyon.app.domain.model.MonthlyDebitProfile
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.repository.SeasonalityRepository
import java.time.LocalDate
import java.time.Month
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/**
 * Reads `canyon_seasonality.json` (scripts/app/generate_canyon_seasonality.py) once, on the first
 * canyon page: about 330 KB of numbers for some 3,500 canyons.
 */
@Singleton
class SeasonalityRepositoryImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val json: Json,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : SeasonalityRepository {

    private val mutex = Mutex()

    @Volatile
    private var table: SeasonalityTable? = null

    override suspend fun get(canyonId: Int): CanyonSeasonality? {
        val loaded = table ?: mutex.withLock {
            table ?: withContext(ioDispatcher) {
                runCatching { parseSeasonalityTable(json, context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }) }
                    .getOrElse { SeasonalityTable() }
            }.also { table = it }
        }
        return loaded.seasonality(canyonId)
    }

    private companion object {
        const val ASSET_PATH = "canyon_seasonality.json"
    }
}

internal fun parseSeasonalityTable(json: Json, payload: String): SeasonalityTable = json.decodeFromString(payload)

/** `canyon_seasonality.json`: see generate_canyon_seasonality.py for the meaning of each number. */
@Serializable
internal data class SeasonalityTable(
    val version: Int = 0,
    val until: String? = null,
    val levels: List<String> = emptyList(),
    /** Canyon id -> 12 months, each the descents at each of [levels], or 0 for a month without any. */
    val canyons: Map<String, List<JsonElement>> = emptyMap(),
) {
    fun seasonality(canyonId: Int): CanyonSeasonality? {
        val months = canyons[canyonId.toString()]?.takeIf { it.size == 12 } ?: return null
        val levelOf = levels.map { name -> NiveauDebit.entries.firstOrNull { it.name == name } }
        return CanyonSeasonality(
            profiles = months.mapIndexed { index, counts ->
                val levelCounts = ((counts as? JsonArray)?.map { it.jsonPrimitive.int }.orEmpty()).zip(levelOf)
                    .mapNotNull { (count, level) -> level?.takeIf { count > 0 }?.let { it to count } }
                    .toMap()
                MonthlyDebitProfile(month = Month.of(index + 1), reportCount = levelCounts.values.sum(), levelCounts = levelCounts)
            },
            until = until?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }
}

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

/**
 * Reads `canyon_seasonality.json` (scripts/app/generate_canyon_seasonality.py) once, on the first
 * canyon page: about 400 KB of numbers for some 3,000 canyons.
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
    /** Canyon id -> 12 months, each [descents, then the reports at each of [levels]]. */
    val own: Map<String, List<List<Int>>> = emptyMap(),
    /** Canyon id -> the months of its neighbours. */
    val near: Map<String, NeighbourSeason> = emptyMap(),
) {
    fun seasonality(canyonId: Int): CanyonSeasonality? {
        val key = canyonId.toString()
        val months = own[key]?.takeIf { it.size == 12 }
        val neighbours = near[key]?.takeIf { it.s.size == 12 && it.n > 0 }
        if (months == null && neighbours == null) return null
        val levelOf = levels.map { name -> NiveauDebit.entries.firstOrNull { it.name == name } }
        return CanyonSeasonality(
            descentsByMonth = months?.map { it.firstOrNull() ?: 0 } ?: List(12) { 0 },
            profiles = months?.mapIndexed { index, counts ->
                val levelCounts = counts.drop(1).zip(levelOf)
                    .mapNotNull { (count, level) -> level?.takeIf { count > 0 }?.let { it to count } }
                    .toMap()
                MonthlyDebitProfile(month = Month.of(index + 1), reportCount = levelCounts.values.sum(), levelCounts = levelCounts)
            }.orEmpty(),
            neighbourShares = neighbours?.s?.map { it / 1000.0 },
            neighbourCount = neighbours?.n ?: 0,
            until = until?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }
}

@Serializable
internal data class NeighbourSeason(val n: Int = 0, val s: List<Int> = emptyList())

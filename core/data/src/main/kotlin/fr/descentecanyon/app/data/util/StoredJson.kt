package fr.descentecanyon.app.data.util

import kotlinx.serialization.json.Json

/**
 * Shared [Json] settings for what the app stores on the phone (database values, preferences, snapshots).
 * Not the server API's instance (`NetworkModule.provideJson` is lenient and omits nulls, which would
 * change how stored values are read and written).
 */
internal object StoredJson {

    /** Reads values written by a later version of the app: unknown fields are ignored. */
    val tolerant: Json = Json { ignoreUnknownKeys = true }

    /** As [tolerant], and writes default values too. */
    val withDefaults: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
}

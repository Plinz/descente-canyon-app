package fr.descentecanyon.app.data.mapper

import fr.descentecanyon.app.data.util.StoredJson
import fr.descentecanyon.app.domain.model.RegulationAttachment
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

// JSON columns and small normalisations shared by the entity mappers.

private val mapperJson = StoredJson.tolerant

@Serializable
private data class RegulationAttachmentPayload(val label: String, val url: String)

internal fun List<String>.toJsonString(): String? {
    if (isEmpty()) return null
    return mapperJson.encodeToString(this)
}

internal fun String?.fromJsonStringList(): List<String> {
    if (this.isNullOrBlank()) return emptyList()
    return runCatching { mapperJson.decodeFromString<List<String>>(this) }.getOrDefault(emptyList())
}

internal fun String?.fromJsonAttachments(): List<RegulationAttachment> {
    if (this.isNullOrBlank()) return emptyList()
    return runCatching {
        mapperJson.decodeFromString<List<RegulationAttachmentPayload>>(this).map {
            RegulationAttachment(it.label, it.url)
        }
    }.getOrDefault(emptyList())
}

internal fun Map<String, List<String>>.toJsonString(): String? {
    if (isEmpty()) return null
    return mapperJson.encodeToString(this)
}

internal fun String?.fromJsonStringMap(): Map<String, List<String>> {
    if (this.isNullOrBlank()) return emptyMap()
    return runCatching { mapperJson.decodeFromString<Map<String, List<String>>>(this) }.getOrDefault(emptyMap())
}

internal fun Float?.normalizedInterest(): Float? = this?.takeIf { it >= 0f }?.coerceAtMost(4f)

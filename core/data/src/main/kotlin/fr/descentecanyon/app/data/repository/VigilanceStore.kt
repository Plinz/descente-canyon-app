package fr.descentecanyon.app.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import fr.descentecanyon.app.data.remote.backend.VigilanceDepartmentDto
import fr.descentecanyon.app.data.remote.backend.VigilanceFileDto
import fr.descentecanyon.app.domain.model.CanyonVigilance
import fr.descentecanyon.app.domain.model.VigilanceBulletin
import fr.descentecanyon.app.domain.model.VigilanceDepartment
import fr.descentecanyon.app.domain.model.VigilanceLevel
import fr.descentecanyon.app.domain.model.VigilancePhenomenon
import fr.descentecanyon.app.domain.model.VigilanceWarning
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.long

/**
 * Météo-France's vigilance bulletin, kept as downloaded (gzipped JSON, checked against the signed
 * manifest) in one file named by its hash, and read once in memory. How old it is, is for the one who
 * shows it to judge ([VigilanceBulletin.isCurrent]).
 */
@Singleton
class VigilanceStore internal constructor(private val directory: File, private val json: Json) {
    @Inject
    constructor(@ApplicationContext context: Context, json: Json) : this(File(context.noBackupFilesDir, DIRECTORY_NAME), json)

    @Volatile
    private var loaded: Pair<String, VigilanceFileDto>? = null

    private val _revision = MutableStateFlow(0)

    /** Changes each time a newer bulletin is kept, or the last one removed. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun installedSha256(): String? = installed()?.name?.removeSuffix(SUFFIX)

    private fun installed(): File? = directory.listFiles { file -> file.name.endsWith(SUFFIX) }?.maxByOrNull { it.lastModified() }

    /** Keeps [gzipped] (already checked against the manifest) as the last bulletin. */
    @Synchronized
    fun install(gzipped: ByteArray, sha256: String) {
        val parsed = decode(gzipped)
        directory.mkdirs()
        val partial = File(directory, "$sha256.part")
        partial.writeBytes(gzipped)
        val target = File(directory, "$sha256$SUFFIX")
        if (!partial.renameTo(target)) {
            partial.delete()
            throw IOException("Cannot keep the vigilance bulletin")
        }
        directory.listFiles()?.filter { it != target }?.forEach { it.delete() }
        loaded = sha256 to parsed
        _revision.update { it + 1 }
    }

    @Synchronized
    fun clear() {
        if (!directory.exists()) return
        loaded = null
        directory.deleteRecursively()
        _revision.update { it + 1 }
    }

    /** The vigilance of the departments [canyonIds] reach; null for canyons outside France or without any file. */
    fun vigilance(canyonIds: Collection<Int>): CanyonVigilance? {
        val file = file() ?: return null
        val reached = canyonIds.flatMap { file.canyons[it.toString()].orEmpty() }.distinct().mapNotNull { file.departments[it] }
        if (reached.isEmpty()) return null
        val covered = reached.filter { it.warnings != null }
        return CanyonVigilance(
            departments = covered.ifEmpty { reached }.map { VigilanceDepartment(it.name, it.url) },
            bulletin = if (covered.isEmpty()) {
                null
            } else {
                VigilanceBulletin(
                    issuedAt = Instant.ofEpochSecond(file.issuedAt),
                    from = Instant.ofEpochSecond(file.from),
                    until = Instant.ofEpochSecond(file.until),
                    warnings = covered.flatMap(::warningsOf),
                )
            },
        )
    }

    @Synchronized
    private fun file(): VigilanceFileDto? {
        val installed = installed() ?: return null
        val sha = installed.name.removeSuffix(SUFFIX)
        loaded?.takeIf { it.first == sha }?.let { return it.second }
        val parsed = runCatching { decode(installed.readBytes()) }.getOrNull() ?: return null
        loaded = sha to parsed
        return parsed
    }

    /** Refuses a file this app cannot read whole: a warning skipped would show as green. */
    private fun decode(gzipped: ByteArray): VigilanceFileDto {
        val text = GZIPInputStream(gzipped.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val parsed = json.decodeFromString(VigilanceFileDto.serializer(), text)
        require(parsed.schema == SCHEMA) { "Unknown vigilance schema ${parsed.schema}" }
        parsed.departments.values.forEach { department ->
            warningsOf(department)
            require(department.url.startsWith("https://")) { "Unexpected link ${department.url}" }
        }
        return parsed
    }

    private fun warningsOf(department: VigilanceDepartmentDto): List<VigilanceWarning> = department.warnings.orEmpty().map { row ->
        VigilanceWarning(
            phenomenon = VigilancePhenomenon.valueOf(row[0].content),
            level = when (row[1].int) {
                2 -> VigilanceLevel.YELLOW
                3 -> VigilanceLevel.ORANGE
                4 -> VigilanceLevel.RED
                else -> throw IllegalArgumentException("Unknown level ${row[1]}")
            },
            department = department.name,
            from = Instant.ofEpochSecond(row[2].long),
            until = Instant.ofEpochSecond(row[3].long),
        )
    }

    internal companion object {
        const val SCHEMA = 1
        private const val DIRECTORY_NAME = "vigilance"
        private const val SUFFIX = ".json.gz"
    }
}

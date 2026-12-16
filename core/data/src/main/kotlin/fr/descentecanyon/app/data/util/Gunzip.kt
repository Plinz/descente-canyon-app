package fr.descentecanyon.app.data.util

import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.appError
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream

private const val GUNZIP_BUFFER_BYTES = 64 * 1024

/**
 * Unzips [packed] into [output] and returns the number of bytes written. Reading stops with
 * [AppError.UnexpectedResponse] as soon as the content would exceed [maxBytes]: a downloaded file
 * announces its size, and a bomb must never be inflated in memory or on disk.
 */
internal fun gunzipLimited(packed: InputStream, output: OutputStream, maxBytes: Long): Long {
    var written = 0L
    GZIPInputStream(packed).use { input ->
        val buffer = ByteArray(GUNZIP_BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            written += read
            if (written > maxBytes) appError(AppError.UnexpectedResponse)
            output.write(buffer, 0, read)
        }
    }
    return written
}

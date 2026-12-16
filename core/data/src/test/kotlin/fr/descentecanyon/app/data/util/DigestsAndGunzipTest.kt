package fr.descentecanyon.app.data.util

import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.AppException
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DigestsAndGunzipTest {

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    @Test
    fun `sha256 is lower-case hex`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256Hex("abc".encodeToByteArray()))
        assertEquals("00ff10", byteArrayOf(0, -1, 16).toHex())
    }

    @Test
    fun `gunzip within the limit returns the content and its size`() {
        val content = ByteArray(200_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        val written = gunzipLimited(gzip(content).inputStream(), out, maxBytes = content.size.toLong())
        assertEquals(content.size.toLong(), written)
        assertArrayEquals(content, out.toByteArray())
    }

    @Test
    fun `gunzip over the limit is an unexpected response`() {
        val content = ByteArray(200_000)
        val error = assertThrows(AppException::class.java) {
            gunzipLimited(gzip(content).inputStream(), ByteArrayOutputStream(), maxBytes = content.size - 1L)
        }
        assertEquals(AppError.UnexpectedResponse, error.error)
    }
}

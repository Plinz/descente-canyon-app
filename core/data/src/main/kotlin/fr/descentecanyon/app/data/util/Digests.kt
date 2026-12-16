package fr.descentecanyon.app.data.util

import java.security.MessageDigest

/** Lower-case hex form of these bytes (a digest, typically). */
internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/** SHA-256 of [bytes], as lower-case hex. */
internal fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

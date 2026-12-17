package `in`.caffeinelabs.cassettecat.data.device

import java.security.MessageDigest

// Shared with the desktop app; change both together.
private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private const val CODE_LENGTH = 6
private const val CHECK_LENGTH = 4

internal fun sha256(vararg parts: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").apply { parts.forEach(::update) }.digest()

private fun String.fingerprintBytes(): ByteArray = split(":").map { it.toInt(16).toByte() }.toByteArray()

internal data class TypedCode(val code: String, val check: String?) {
    companion object {
        fun of(text: String): TypedCode {
            val characters = text.uppercase().filter(Char::isLetterOrDigit)
            return TypedCode(characters.take(CODE_LENGTH), characters.drop(CODE_LENGTH).ifEmpty { null })
        }
    }
}

/** The code is hashed in, so someone on the Wi-Fi without it can't forge a matching certificate. */
internal fun codeCheck(code: String, fingerprint: String): String =
    sha256("CassetteCat code 1\u0000".toByteArray(), code.toByteArray(), fingerprint.fingerprintBytes())
        .take(CHECK_LENGTH).joinToString("") { CODE_ALPHABET[it.toInt() and 31].toString() }

internal fun pairingNumber(fingerprint: String, phoneRandom: ByteArray, computerRandom: ByteArray): String {
    val digest = sha256("CassetteCat number 1\u0000".toByteArray(), fingerprint.fingerprintBytes(), phoneRandom, computerRandom)
    val number = digest.take(4).fold(0L) { all, byte -> (all shl 8) or (byte.toLong() and 0xff) } % 1_000_000
    return number.toString().padStart(6, '0').chunked(3).joinToString(" ")
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

internal fun String.nonceBytes(): ByteArray? =
    takeIf { it.length == 32 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray()

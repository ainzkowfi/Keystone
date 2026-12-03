package com.example.core.crypto

import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

data class TotpConfig(
    val secretBase32: String,
    val digits: Int = 6,
    val periodSeconds: Int = 30,
    val algorithm: String = "SHA1",
    val issuer: String = "",
    val accountName: String = ""
)

data class TotpCode(
    val code: String,
    val remainingSeconds: Int,
    val periodSeconds: Int
)

/**
 * RFC 6238 TOTP & RFC 4226 HOTP offline generator with Base32 decoding and otpauth:// URI parsing.
 */
object TotpEngine {

    fun generateCode(
        secretBase32: String,
        digits: Int = 6,
        periodSeconds: Int = 30,
        algorithm: String = "SHA1",
        epochSeconds: Long = System.currentTimeMillis() / 1000L
    ): TotpCode? {
        val keyBytes = decodeBase32(secretBase32) ?: return null
        if (keyBytes.isEmpty() || periodSeconds <= 0) return null
        return try {
            val counter = epochSeconds / periodSeconds
            val remaining = (periodSeconds - (epochSeconds % periodSeconds)).toInt()
            val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()

            val jcaAlg = when (algorithm.uppercase()) {
                "SHA256" -> "HmacSHA256"
                "SHA512" -> "HmacSHA512"
                else -> "HmacSHA1"
            }
            val mac = Mac.getInstance(jcaAlg)
            mac.init(SecretKeySpec(keyBytes, jcaAlg))
            val hmac = mac.doFinal(counterBytes)

            val offset = hmac.last().toInt() and 0x0F
            val binary =
                ((hmac[offset].toInt() and 0x7F) shl 24) or
                    ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
                    ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
                    (hmac[offset + 3].toInt() and 0xFF)

            val safeDigits = if (digits == 8) 8 else 6
            val mod = 10.0.pow(safeDigits).toInt()
            val otp = (binary % mod).toString().padStart(safeDigits, '0')
            TotpCode(
                code = otp,
                remainingSeconds = remaining,
                periodSeconds = periodSeconds
            )
        } catch (_: Exception) {
            null
        } finally {
            MemoryWipe.wipe(keyBytes)
        }
    }

    fun parseOtpAuthUri(raw: String): TotpConfig? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("otpauth://", ignoreCase = true)) return null
        return runCatching {
            val uri = URI(trimmed)
            if (!uri.host.equals("totp", ignoreCase = true)) return null
            val queryParams = parseQuery(uri.rawQuery.orEmpty())
            val secret = queryParams["secret"]?.trim().orEmpty()
            if (decodeBase32(secret) == null) return null

            val pathLabel = uri.path?.trimStart('/').orEmpty()
            val labelParts = pathLabel.split(":", limit = 2)
            val issuerFromPath = if (labelParts.size == 2) labelParts[0] else ""
            val accountName = if (labelParts.size == 2) labelParts[1] else pathLabel
            val issuer = queryParams["issuer"] ?: issuerFromPath

            val digits = queryParams["digits"]?.toIntOrNull()?.let {
                if (it == 8) 8 else 6
            } ?: 6
            val period = queryParams["period"]?.toIntOrNull()?.coerceIn(10, 120) ?: 30
            val algorithm = queryParams["algorithm"]?.uppercase() ?: "SHA1"

            TotpConfig(
                secretBase32 = normalizeBase32(secret),
                digits = digits,
                periodSeconds = period,
                algorithm = algorithm,
                issuer = issuer,
                accountName = accountName
            )
        }.getOrNull()
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    fun isValidBase32(secret: String): Boolean {
        val decoded = decodeBase32(secret) ?: return false
        val valid = decoded.isNotEmpty()
        MemoryWipe.wipe(decoded)
        return valid
    }

    fun normalizeBase32(secret: String): String =
        secret.uppercase().filter { it in BASE32_ALPHABET }

    fun decodeBase32(input: String): ByteArray? {
        val cleaned = input.trim().uppercase().replace("=", "").replace(" ", "").replace("-", "")
        if (cleaned.isEmpty()) return null
        val out = ByteArray((cleaned.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        var index = 0

        for (ch in cleaned) {
            val value = BASE32_LOOKUP[ch.code]
            if (value < 0) return null
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                if (index < out.size) {
                    out[index++] = ((buffer shr (bitsLeft - 8)) and 0xFF).toByte()
                }
                bitsLeft -= 8
            }
        }
        return if (index == out.size) out else out.copyOf(index)
    }

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val BASE32_LOOKUP = IntArray(128) { -1 }.apply {
        BASE32_ALPHABET.forEachIndexed { idx, c -> this[c.code] = idx }
    }
}

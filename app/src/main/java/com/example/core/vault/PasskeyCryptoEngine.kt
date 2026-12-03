package com.example.core.vault

import com.example.core.crypto.MemoryWipe
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

data class CreatedPasskeyMaterial(
    val credentialIdB64Url: String,
    val privateKeyDerB64: String,
    val publicKeyCoseB64: String,
    val registrationResponseJson: String
)

data class SignedPasskeyAssertion(
    val assertionResponseJson: String,
    val updatedSignCount: Long
)

/**
 * 100% offline WebAuthn/FIDO2 ECDSA P-256 (ES256) keypair generator and assertion signer.
 * Relying-party apps/browsers perform the network WebAuthn exchange and delegate only
 * local key creation and assertion signing to Keystone.
 */
object PasskeyCryptoEngine {

    fun createPasskey(
        rpId: String,
        challengeB64Url: String?,
        clientDataHash: ByteArray?,
        origin: String
    ): CreatedPasskeyMaterial {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val keyPair = kpg.generateKeyPair()
        val publicKey = keyPair.public as ECPublicKey
        val privateKey = keyPair.private as ECPrivateKey

        val credentialId = MemoryWipe.randomBytes(32)
        val credentialIdB64Url = base64UrlEncode(credentialId)
        val privateKeyDer = privateKey.encoded
        val cosePublicKey = encodeEc2CoseKey(publicKey)

        val rpIdHash = sha256(rpId.toByteArray(Charsets.UTF_8))
        val flags = 0x5D.toByte() // UP(0x01) | UV(0x04) | BE(0x08) | BS(0x10) | AT(0x40)
        val signCountBytes = ByteBuffer.allocate(4).putInt(1).array()
        val aaguid = ByteArray(16) // Zero AAGUID for privacy-preserving offline provider
        val credIdLenBytes = ByteBuffer.allocate(2).putShort(credentialId.size.toShort()).array()

        val authData = ByteArrayOutputStream().apply {
            write(rpIdHash)
            write(byteArrayOf(flags))
            write(signCountBytes)
            write(aaguid)
            write(credIdLenBytes)
            write(credentialId)
            write(cosePublicKey)
        }.toByteArray()

        val attestationObject = encodeNoneAttestationCbor(authData)

        val clientDataJson = buildJsonObject {
            put("type", "webauthn.create")
            put("challenge", challengeB64Url.orEmpty())
            put("origin", origin)
        }.toString()

        val responseJson = buildJsonObject {
            put("id", credentialIdB64Url)
            put("rawId", credentialIdB64Url)
            put("type", "public-key")
            put("authenticatorAttachment", "platform")
            putJsonObject("response") {
                put("clientDataJSON", base64UrlEncode(clientDataJson.toByteArray(Charsets.UTF_8)))
                put("attestationObject", base64UrlEncode(attestationObject))
                putJsonArray("transports") { add("internal") }
            }
        }.toString()

        val privB64 = Base64.getEncoder().encodeToString(privateKeyDer)
        MemoryWipe.wipe(privateKeyDer)

        return CreatedPasskeyMaterial(
            credentialIdB64Url = credentialIdB64Url,
            privateKeyDerB64 = privB64,
            publicKeyCoseB64 = Base64.getEncoder().encodeToString(cosePublicKey),
            registrationResponseJson = responseJson
        )
    }

    fun signAssertion(
        entry: VaultEntryEntity,
        challengeB64Url: String?,
        clientDataHash: ByteArray?,
        origin: String
    ): SignedPasskeyAssertion {
        val privBytes = Base64.getDecoder().decode(entry.passkeyPrivateKeyDerB64)
        return try {
            val keyFactory = KeyFactory.getInstance("EC")
            val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(privBytes))

            val nextSignCount = entry.passkeySignCount + 1L
            val rpIdHash = sha256(entry.passkeyRpId.toByteArray(Charsets.UTF_8))
            val flags = 0x1D.toByte() // UP | UV | BE | BS
            val signCountBytes = ByteBuffer.allocate(4).putInt(nextSignCount.toInt()).array()

            val authData = ByteArrayOutputStream().apply {
                write(rpIdHash)
                write(byteArrayOf(flags))
                write(signCountBytes)
            }.toByteArray()

            val clientDataJsonBytes = buildJsonObject {
                put("type", "webauthn.get")
                put("challenge", challengeB64Url.orEmpty())
                put("origin", origin)
            }.toString().toByteArray(Charsets.UTF_8)

            val effectiveClientHash = clientDataHash ?: sha256(clientDataJsonBytes)
            val signedPayload = ByteArrayOutputStream().apply {
                write(authData)
                write(effectiveClientHash)
            }.toByteArray()

            val signature = Signature.getInstance("SHA256withECDSA").apply {
                initSign(privateKey)
                update(signedPayload)
            }.sign()

            val responseJson = buildJsonObject {
                put("id", entry.passkeyCredentialId)
                put("rawId", entry.passkeyCredentialId)
                put("type", "public-key")
                put("authenticatorAttachment", "platform")
                putJsonObject("response") {
                    put("clientDataJSON", base64UrlEncode(clientDataJsonBytes))
                    put("authenticatorData", base64UrlEncode(authData))
                    put("signature", base64UrlEncode(signature))
                    if (entry.passkeyUserId.isNotBlank()) {
                        put("userHandle", entry.passkeyUserId)
                    }
                }
            }.toString()

            SignedPasskeyAssertion(
                assertionResponseJson = responseJson,
                updatedSignCount = nextSignCount
            )
        } finally {
            MemoryWipe.wipe(privBytes)
        }
    }

    private fun encodeEc2CoseKey(publicKey: ECPublicKey): ByteArray {
        val x = unsignedFixed32(publicKey.w.affineX)
        val y = unsignedFixed32(publicKey.w.affineY)
        // CBOR map(5): {1: 2 (EC2), 3: -7 (ES256), -1: 1 (P-256), -2: x, -3: y}
        return ByteArrayOutputStream().apply {
            write(0xA5) // map of 5 pairs
            write(0x01); write(0x02) // 1: 2
            write(0x03); write(0x26) // 3: -7 (negative int -(1+6))
            write(0x20); write(0x01) // -1: 1
            write(0x21); writeCborBytes(x) // -2: x
            write(0x22); writeCborBytes(y) // -3: y
        }.toByteArray()
    }

    private fun encodeNoneAttestationCbor(authData: ByteArray): ByteArray {
        // CBOR map(3): {"fmt": "none", "attStmt": {}, "authData": bstr}
        return ByteArrayOutputStream().apply {
            write(0xA3) // map(3)
            writeCborText("fmt"); writeCborText("none")
            writeCborText("attStmt"); write(0xA0) // empty map
            writeCborText("authData"); writeCborBytes(authData)
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeCborText(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeCborHeader(3, bytes.size)
        write(bytes)
    }

    private fun ByteArrayOutputStream.writeCborBytes(bytes: ByteArray) {
        writeCborHeader(2, bytes.size)
        write(bytes)
    }

    private fun ByteArrayOutputStream.writeCborHeader(majorType: Int, length: Int) {
        val prefix = majorType shl 5
        when {
            length < 24 -> write(prefix or length)
            length < 256 -> {
                write(prefix or 24)
                write(length)
            }
            else -> {
                write(prefix or 25)
                write((length shr 8) and 0xFF)
                write(length and 0xFF)
            }
        }
    }

    private fun unsignedFixed32(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size > 32 -> raw.copyOfRange(raw.size - 32, raw.size)
            else -> ByteArray(32).also { dst ->
                System.arraycopy(raw, 0, dst, 32 - raw.size, raw.size)
            }
        }
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun base64UrlEncode(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

package com.example

import com.example.core.crypto.AeadCipher
import com.example.core.crypto.GeneratorMode
import com.example.core.crypto.MemoryWipe
import com.example.core.crypto.PasswordGenerator
import com.example.core.crypto.PasswordOptions
import com.example.core.crypto.TotpEngine
import com.example.core.vault.PasskeyCryptoEngine
import com.example.core.vault.VaultEntryEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.security.GeneralSecurityException

class CryptoAndTotpTest {

    @Test
    fun `memory wipe zeroes byte array char array and direct byte buffer`() {
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        val chars = charArrayOf('s', 'e', 'c', 'r', 'e', 't')
        val direct = ByteBuffer.allocateDirect(4).apply {
            put(byteArrayOf(9, 8, 7, 6))
            flip()
        }

        MemoryWipe.wipe(bytes)
        MemoryWipe.wipe(chars)
        MemoryWipe.wipe(direct)

        assertArrayEquals(ByteArray(5), bytes)
        assertTrue(chars.all { it == '\u0000' })
        direct.clear()
        for (i in 0 until 4) {
            assertEquals(0.toByte(), direct.get(i))
        }
    }

    @Test
    fun `tink aead encrypt decrypt succeeds and rejects wrong key`() {
        val key = MemoryWipe.randomBytes(32)
        val wrongKey = MemoryWipe.randomBytes(32)
        val aad = "keystone-test-aad".toByteArray()
        val plaintext = "32-byte-dek-payload-for-sqlcipher".toByteArray()

        val ciphertext = AeadCipher.encrypt(key, plaintext, aad)
        val decrypted = AeadCipher.decrypt(key, ciphertext, aad)
        assertArrayEquals(plaintext, decrypted)

        var failed = false
        try {
            AeadCipher.decrypt(wrongKey, ciphertext, aad)
        } catch (_: GeneralSecurityException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `totp matches rfc 6238 sha1 vector and parses otpauth uri`() {
        // RFC 6238 Appendix B test vector for ASCII "12345678901234567890" (Base32: GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ)
        val base32Secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        val codeAt59 = TotpEngine.generateCode(
            secretBase32 = base32Secret,
            digits = 8,
            periodSeconds = 30,
            algorithm = "SHA1",
            epochSeconds = 59L
        )
        assertNotNull(codeAt59)
        assertEquals("94287082", codeAt59?.code)

        val uri = "otpauth://totp/GitHub:octocat?secret=JBSWY3DPEHPK3PXP&issuer=GitHub&digits=6&period=30"
        val parsed = TotpEngine.parseOtpAuthUri(uri)
        assertNotNull(parsed)
        assertEquals("JBSWY3DPEHPK3PXP", parsed?.secretBase32)
        assertEquals("GitHub", parsed?.issuer)
        assertEquals("octocat", parsed?.accountName)
    }

    @Test
    fun `password generator honors length and passphrase options`() {
        val charPwd = PasswordGenerator.generate(
            PasswordOptions(mode = GeneratorMode.CHARACTERS, length = 24, excludeAmbiguous = true)
        )
        assertEquals(24, charPwd.length)
        assertFalse(charPwd.any { it in "0O1lI|" })

        val phrase = PasswordGenerator.generate(
            PasswordOptions(mode = GeneratorMode.PASSPHRASE, wordCount = 5, separator = "-")
        )
        assertEquals(5, phrase.split("-").size)
    }

    @Test
    fun `offline passkey creation and assertion signing succeed`() {
        val created = PasskeyCryptoEngine.createPasskey(
            rpId = "example.com",
            challengeB64Url = "dGVzdC1jaGFsbGVuZ2U",
            clientDataHash = null,
            origin = "https://example.com"
        )
        assertTrue(created.credentialIdB64Url.isNotBlank())
        assertTrue(created.registrationResponseJson.contains("attestationObject"))

        val entry = VaultEntryEntity(
            title = "Example",
            passkeyRpId = "example.com",
            passkeyCredentialId = created.credentialIdB64Url,
            passkeyPrivateKeyDerB64 = created.privateKeyDerB64,
            passkeyPublicKeyCoseB64 = created.publicKeyCoseB64,
            passkeySignCount = 1L
        )
        val signed = PasskeyCryptoEngine.signAssertion(
            entry = entry,
            challengeB64Url = "dGVzdC1jaGFsbGVuZ2U",
            clientDataHash = null,
            origin = "https://example.com"
        )
        assertEquals(2L, signed.updatedSignCount)
        assertTrue(signed.assertionResponseJson.contains("signature"))
    }
}

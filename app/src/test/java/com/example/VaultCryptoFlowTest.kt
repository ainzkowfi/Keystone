package com.example

import com.example.core.crypto.AeadCipher
import com.example.core.crypto.Argon2Params
import com.example.core.crypto.JvmFallbackTestKeyDerivationEngine
import com.example.core.crypto.MemoryWipe
import com.example.core.vault.VaultRepository
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException

class VaultCryptoFlowTest {

    private val kdf = JvmFallbackTestKeyDerivationEngine()
    private val slotAad = "keystone-slot-a-v1".toByteArray(Charsets.UTF_8)

    @Test
    fun `dual slot dek wrapping unlocks with right password fails with wrong and rotates master password`() {
        val dek = MemoryWipe.randomBytes(32)
        val salt = MemoryWipe.randomBytes(16)
        val params = Argon2Params()
        val initialPassword = "master-password-v1".toCharArray()

        val kek1 = kdf.deriveKey(initialPassword, salt, params)
        val wrappedDek1 = AeadCipher.encrypt(kek1, dek, slotAad)
        MemoryWipe.wipe(kek1)
        MemoryWipe.wipe(initialPassword)

        // Wrong password must throw GeneralSecurityException
        val wrongKek = kdf.deriveKey("wrong-password".toCharArray(), salt, params)
        var rejected = false
        try {
            AeadCipher.decrypt(wrongKek, wrappedDek1, slotAad)
        } catch (_: GeneralSecurityException) {
            rejected = true
        } finally {
            MemoryWipe.wipe(wrongKek)
        }
        assertTrue(rejected)

        // Right password unwraps exact DEK
        val rightKek = kdf.deriveKey("master-password-v1".toCharArray(), salt, params)
        val unwrappedDek = AeadCipher.decrypt(rightKek, wrappedDek1, slotAad)
        MemoryWipe.wipe(rightKek)
        assertArrayEquals(dek, unwrappedDek)

        // Rotating master password re-wraps the same DEK under new salt & KEK
        val newSalt = MemoryWipe.randomBytes(16)
        val newKek = kdf.deriveKey("master-password-v2".toCharArray(), newSalt, params)
        val wrappedDek2 = AeadCipher.encrypt(newKek, unwrappedDek, slotAad)
        MemoryWipe.wipe(newKek)

        val verifyNewKek = kdf.deriveKey("master-password-v2".toCharArray(), newSalt, params)
        val unwrappedAfterRotation = AeadCipher.decrypt(verifyNewKek, wrappedDek2, slotAad)
        assertArrayEquals(dek, unwrappedAfterRotation)
    }

    @Test
    fun `domain normalization strips scheme port path and www`() {
        assertEquals("github.com", VaultRepository.normalizeDomain("https://www.github.com/login"))
        assertEquals("accounts.google.com", VaultRepository.normalizeDomain("http://accounts.google.com:8443/v3"))
        assertEquals("", VaultRepository.normalizeDomain("   "))
    }

    @Test
    fun `long secret api key entry serializes cleanly in encrypted backup payload`() {
        val longKey = "sk_live_" + "A1b2C3d4E5f6G7h8I9j0".repeat(25)
        val entry = com.example.core.vault.VaultEntryEntity(
            type = com.example.core.vault.VaultEntryType.SECRET.name,
            title = "Production API Key",
            secretCategory = "API Key",
            secretValue = longKey
        )
        assertTrue(entry.hasSecret())
        assertEquals(com.example.core.vault.VaultEntryType.SECRET, entry.entryType())

        val payload = com.example.core.vault.VaultBackupPayload(
            exportedAtMillis = 123456L,
            entries = listOf(entry)
        )
        val json = kotlinx.serialization.json.Json.encodeToString(
            com.example.core.vault.VaultBackupPayload.serializer(),
            payload
        )
        val decoded = kotlinx.serialization.json.Json.decodeFromString(
            com.example.core.vault.VaultBackupPayload.serializer(),
            json
        )
        assertEquals(longKey, decoded.entries.single().secretValue)
        assertEquals("API Key", decoded.entries.single().secretCategory)
    }
}

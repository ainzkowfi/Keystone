package com.example

import android.content.ContextWrapper
import com.example.core.crypto.AeadCipher
import com.example.core.crypto.Argon2Params
import com.example.core.crypto.JvmFallbackTestKeyDerivationEngine
import com.example.core.crypto.MemoryWipe
import com.example.core.vault.DomainAliasEntity
import com.example.core.vault.VaultBackupPayload
import com.example.core.vault.VaultEntryEntity
import com.example.core.vault.VaultEntryType
import com.example.core.vault.VaultRepository
import com.example.core.vault.backup.BackupFormatException
import com.example.core.vault.backup.EncryptedBackupManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `domain matching handles subdomains and rejects unrelated or second-level tlds`() {
        assertTrue(VaultRepository.domainsMatch("github.com", "github.com"))
        assertTrue(VaultRepository.domainsMatch("github.com", "gist.github.com"))
        assertTrue(VaultRepository.domainsMatch("login.github.com", "github.com"))
        assertTrue(VaultRepository.domainsMatch("accounts.github.com", "gist.github.com"))
        assertFalse(VaultRepository.domainsMatch("github.com", "evilgithub.com"))
        assertFalse(VaultRepository.domainsMatch("foo.co.uk", "bar.co.uk"))
    }

    @Test
    fun `long secret api key entry serializes cleanly in encrypted backup payload`() {
        val longKey = "sk_live_" + "A1b2C3d4E5f6G7h8I9j0".repeat(25)
        val entry = VaultEntryEntity(
            type = VaultEntryType.SECRET.name,
            title = "Production API Key",
            secretCategory = "API Key",
            secretValue = longKey
        )
        assertTrue(entry.hasSecret())
        assertEquals(VaultEntryType.SECRET, entry.entryType())

        val payload = VaultBackupPayload(
            exportedAtMillis = 123456L,
            entries = listOf(entry)
        )
        val json = kotlinx.serialization.json.Json.encodeToString(
            VaultBackupPayload.serializer(),
            payload
        )
        val decoded = kotlinx.serialization.json.Json.decodeFromString(
            VaultBackupPayload.serializer(),
            json
        )
        assertEquals(longKey, decoded.entries.single().secretValue)
        assertEquals("API Key", decoded.entries.single().secretCategory)
    }

    @Test
    fun `encrypted backup roundtrip handles BOM wrong passphrase and invalid format`() {
        val backupManager = EncryptedBackupManager(ContextWrapper(null), kdf)
        val payload = VaultBackupPayload(
            exportedAtMillis = 999_000L,
            entries = listOf(
                VaultEntryEntity(
                    type = VaultEntryType.LOGIN.name,
                    title = "GitHub",
                    username = "octocat",
                    password = "correct-horse-battery-staple",
                    webDomain = "github.com"
                )
            ),
            aliases = listOf(
                DomainAliasEntity(
                    packageName = "com.github.android",
                    signingCertSha256 = "AA:BB",
                    webDomain = "github.com"
                )
            )
        )

        val encoded = backupManager.encodeEnvelopeBytes(payload, "backup-passphrase".toCharArray())
        val withBomAndWhitespace = ("\uFEFF  " + encoded.toString(Charsets.UTF_8) + "\n ")
            .toByteArray(Charsets.UTF_8)

        val decoded = backupManager.decodeEnvelopeBytes(withBomAndWhitespace, "backup-passphrase".toCharArray())
        assertEquals(1, decoded.entries.size)
        assertEquals("octocat", decoded.entries.single().username)
        assertEquals(1, decoded.aliases.size)

        var wrongPassRejected = false
        try {
            backupManager.decodeEnvelopeBytes(encoded, "wrong-passphrase".toCharArray())
        } catch (_: GeneralSecurityException) {
            wrongPassRejected = true
        }
        assertTrue(wrongPassRejected)

        var invalidFormatRejected = false
        try {
            backupManager.decodeEnvelopeBytes("not-a-backup".toByteArray(), "backup-passphrase".toCharArray())
        } catch (_: BackupFormatException) {
            invalidFormatRejected = true
        }
        assertTrue(invalidFormatRejected)
    }

    @Test
    fun `multi android package list parses deduplicates and roundtrips through backup`() {
        val joined = VaultEntryEntity.joinCommaList(
            listOf(" com.example.app ", "com.example.app.beta", "com.example.app", "")
        )
        assertEquals("com.example.app, com.example.app.beta", joined)

        val entry = VaultEntryEntity(
            type = VaultEntryType.LOGIN.name,
            title = "Example",
            username = "user",
            password = "pw",
            appPackageName = "com.example.app; com.example.app.beta\ncom.example.app"
        )
        assertEquals(listOf("com.example.app", "com.example.app.beta"), entry.linkedPackages())

        val payload = VaultBackupPayload(exportedAtMillis = 1L, entries = listOf(entry))
        val json = kotlinx.serialization.json.Json.encodeToString(VaultBackupPayload.serializer(), payload)
        val decoded = kotlinx.serialization.json.Json.decodeFromString(VaultBackupPayload.serializer(), json)
        assertEquals(listOf("com.example.app", "com.example.app.beta"), decoded.entries.single().linkedPackages())
    }
}

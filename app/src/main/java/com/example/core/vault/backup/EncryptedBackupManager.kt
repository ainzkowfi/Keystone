package com.example.core.vault.backup

import android.content.Context
import android.net.Uri
import com.example.core.crypto.AeadCipher
import com.example.core.crypto.Argon2KeyDerivationEngine
import com.example.core.crypto.Argon2Params
import com.example.core.crypto.KeyDerivationEngine
import com.example.core.crypto.MemoryWipe
import com.example.core.vault.VaultBackupPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.Base64

@Serializable
data class EncryptedBackupEnvelope(
    val magic: String = "KEYSTONE_BACKUP_V1",
    val saltB64: String,
    val mCostKiB: Int,
    val tCost: Int,
    val parallelism: Int,
    val ciphertextB64: String
)

class BackupFormatException(message: String) : IllegalArgumentException(message)

/**
 * Handles offline AEAD-encrypted local vault backups via Storage Access Framework (SAF).
 */
class EncryptedBackupManager(
    private val context: Context,
    private val kdfEngine: KeyDerivationEngine = Argon2KeyDerivationEngine()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeEnvelopeBytes(
        payload: VaultBackupPayload,
        backupPasswordChars: CharArray
    ): ByteArray {
        if (backupPasswordChars.isEmpty()) {
            throw BackupFormatException("Enter a backup passphrase")
        }
        val plaintextBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val salt = MemoryWipe.randomBytes(16)
        val params = Argon2Params()
        val key = kdfEngine.deriveKey(backupPasswordChars, salt, params)
        return try {
            val ciphertext = AeadCipher.encrypt(key, plaintextBytes, BACKUP_AAD)
            val encoder = Base64.getEncoder()
            val envelope = EncryptedBackupEnvelope(
                saltB64 = encoder.encodeToString(salt),
                mCostKiB = params.mCostKiB,
                tCost = params.tCostIterations,
                parallelism = params.parallelism,
                ciphertextB64 = encoder.encodeToString(ciphertext)
            )
            json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
        } finally {
            MemoryWipe.wipe(plaintextBytes)
            MemoryWipe.wipe(salt)
            MemoryWipe.wipe(key)
        }
    }

    fun decodeEnvelopeBytes(
        rawEnvelopeBytes: ByteArray,
        backupPasswordChars: CharArray
    ): VaultBackupPayload {
        if (backupPasswordChars.isEmpty()) {
            throw BackupFormatException("Enter your backup passphrase")
        }
        if (rawEnvelopeBytes.isEmpty()) {
            throw BackupFormatException("Selected backup file is empty")
        }
        val rawEnvelope = rawEnvelopeBytes
            .toString(Charsets.UTF_8)
            .trim()
            .removePrefix("\uFEFF")

        val envelope = try {
            json.decodeFromString<EncryptedBackupEnvelope>(rawEnvelope)
        } catch (_: Exception) {
            throw BackupFormatException("Unsupported or unreadable backup file")
        }

        if (envelope.magic != "KEYSTONE_BACKUP_V1") {
            throw BackupFormatException("Unsupported backup format")
        }
        if (envelope.mCostKiB <= 0 || envelope.tCost <= 0 || envelope.parallelism <= 0) {
            throw BackupFormatException("Corrupted backup parameters")
        }

        val decoder = Base64.getDecoder()
        val salt = try {
            decoder.decode(envelope.saltB64.trim())
        } catch (_: Exception) {
            throw BackupFormatException("Corrupted backup file")
        }
        val ciphertext = try {
            decoder.decode(envelope.ciphertextB64.trim())
        } catch (_: Exception) {
            throw BackupFormatException("Corrupted backup file")
        }

        val params = Argon2Params(
            mCostKiB = envelope.mCostKiB,
            tCostIterations = envelope.tCost,
            parallelism = envelope.parallelism
        )
        val key = kdfEngine.deriveKey(backupPasswordChars, salt, params)
        return try {
            val plaintext = AeadCipher.decrypt(key, ciphertext, BACKUP_AAD)
            try {
                json.decodeFromString<VaultBackupPayload>(
                    plaintext.toString(Charsets.UTF_8)
                )
            } finally {
                MemoryWipe.wipe(plaintext)
            }
        } finally {
            MemoryWipe.wipe(salt)
            MemoryWipe.wipe(key)
        }
    }

    suspend fun exportToUri(
        uri: Uri,
        payload: VaultBackupPayload,
        backupPasswordChars: CharArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val serializedBytes = encodeEnvelopeBytes(payload, backupPasswordChars)
            val stream = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")
            }.getOrNull() ?: context.contentResolver.openOutputStream(uri)
            ?: throw IOException("Could not open selected backup destination")

            stream.use { out ->
                out.write(serializedBytes)
                out.flush()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        backupPasswordChars: CharArray
    ): Result<VaultBackupPayload> = withContext(Dispatchers.IO) {
        try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes()
            } ?: throw IOException("Could not open selected backup file")

            Result.success(decodeEnvelopeBytes(rawBytes, backupPasswordChars))
        } catch (e: GeneralSecurityException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        private val BACKUP_AAD = "keystone-backup-v1".toByteArray(Charsets.UTF_8)
    }
}

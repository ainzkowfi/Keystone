package com.example.core.vault.backup

import android.content.Context
import android.net.Uri
import android.util.Base64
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

@Serializable
data class EncryptedBackupEnvelope(
    val magic: String = "KEYSTONE_BACKUP_V1",
    val saltB64: String,
    val mCostKiB: Int,
    val tCost: Int,
    val parallelism: Int,
    val ciphertextB64: String
)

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

    suspend fun exportToUri(
        uri: Uri,
        payload: VaultBackupPayload,
        backupPasswordChars: CharArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val plaintextBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val salt = MemoryWipe.randomBytes(16)
            val params = Argon2Params()
            val key = kdfEngine.deriveKey(backupPasswordChars, salt, params)
            try {
                val ciphertext = AeadCipher.encrypt(key, plaintextBytes, BACKUP_AAD)
                val envelope = EncryptedBackupEnvelope(
                    saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                    mCostKiB = params.mCostKiB,
                    tCost = params.tCostIterations,
                    parallelism = params.parallelism,
                    ciphertextB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
                )
                val serialized = json.encodeToString(envelope)
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(serialized.toByteArray(Charsets.UTF_8))
                    stream.flush()
                } ?: error("Could not open selected backup file for writing")
                Result.success(Unit)
            } finally {
                MemoryWipe.wipe(plaintextBytes)
                MemoryWipe.wipe(salt)
                MemoryWipe.wipe(key)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        backupPasswordChars: CharArray
    ): Result<VaultBackupPayload> = withContext(Dispatchers.IO) {
        try {
            val rawEnvelope = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            } ?: error("Could not open selected backup file")

            val envelope = json.decodeFromString<EncryptedBackupEnvelope>(rawEnvelope)
            if (envelope.magic != "KEYSTONE_BACKUP_V1") {
                error("Unsupported backup format")
            }
            val salt = Base64.decode(envelope.saltB64, Base64.NO_WRAP)
            val ciphertext = Base64.decode(envelope.ciphertextB64, Base64.NO_WRAP)
            val params = Argon2Params(
                mCostKiB = envelope.mCostKiB,
                tCostIterations = envelope.tCost,
                parallelism = envelope.parallelism
            )
            val key = kdfEngine.deriveKey(backupPasswordChars, salt, params)
            try {
                val plaintext = AeadCipher.decrypt(key, ciphertext, BACKUP_AAD)
                val payload = json.decodeFromString<VaultBackupPayload>(
                    plaintext.toString(Charsets.UTF_8)
                )
                MemoryWipe.wipe(plaintext)
                Result.success(payload)
            } finally {
                MemoryWipe.wipe(salt)
                MemoryWipe.wipe(key)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        private val BACKUP_AAD = "keystone-backup-v1".toByteArray(Charsets.UTF_8)
    }
}

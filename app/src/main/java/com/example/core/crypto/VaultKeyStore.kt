package com.example.core.crypto

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.GeneralSecurityException
import javax.crypto.Cipher

private val Context.vaultKeySlotDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "keystone_vault_slots"
)

data class VaultSlotMetadata(
    val isInitialized: Boolean = false,
    val biometricEnabled: Boolean = false,
    val biometricInvalidated: Boolean = false,
    val autoLockTimeoutSeconds: Int = 60,
    val lastBackupTimestamp: Long = 0L,
    val screenSecurityOverride: Boolean? = null,
    val requireBiometricForActions: Boolean = true,
    val mCostKiB: Int = Argon2Params.DEFAULT_M_COST_KIB,
    val tCostIterations: Int = Argon2Params.DEFAULT_T_COST,
    val parallelism: Int = Argon2Params.DEFAULT_PARALLELISM
)

/**
 * Dual-slot key hierarchy persisted in Preferences DataStore (paired with Google Tink AES-256-GCM
 * and Android Keystore BIOMETRIC_STRONG).
 *
 * Slot A wraps the 256-bit DEK with an ephemeral Argon2id KEK derived from the Master Password.
 * Slot B wraps a second copy of the same DEK with an Android Keystore key unlocked via BiometricPrompt.
 */
class VaultKeyStore(
    private val context: Context,
    private val kdfEngine: KeyDerivationEngine = Argon2KeyDerivationEngine(),
    private val biometricKeyManager: KeystoreBiometricKeyManager = KeystoreBiometricKeyManager()
) {
    private object Keys {
        val INITIALIZED = booleanPreferencesKey("vault_initialized")
        val SALT_B64 = stringPreferencesKey("slot_a_salt")
        val WRAPPED_DEK_A_B64 = stringPreferencesKey("slot_a_wrapped_dek")
        val M_COST_KIB = intPreferencesKey("slot_a_m_cost_kib")
        val T_COST = intPreferencesKey("slot_a_t_cost")
        val PARALLELISM = intPreferencesKey("slot_a_parallelism")

        val BIOMETRIC_ENABLED = booleanPreferencesKey("slot_b_enabled")
        val BIOMETRIC_INVALIDATED = booleanPreferencesKey("slot_b_invalidated")
        val BIOMETRIC_IV_B64 = stringPreferencesKey("slot_b_iv")
        val WRAPPED_DEK_B_B64 = stringPreferencesKey("slot_b_wrapped_dek")

        val AUTO_LOCK_SECONDS = intPreferencesKey("auto_lock_seconds")
        val LAST_BACKUP_TS = longPreferencesKey("last_backup_ts")
        val SCREEN_SECURITY_OVERRIDE = booleanPreferencesKey("screen_security_override")
        val REQUIRE_BIOMETRIC_FOR_ACTIONS = booleanPreferencesKey("require_biometric_for_actions")
    }

    val metadataFlow: Flow<VaultSlotMetadata> = context.vaultKeySlotDataStore.data.map { prefs ->
        VaultSlotMetadata(
            isInitialized = prefs[Keys.INITIALIZED] ?: false,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            biometricInvalidated = prefs[Keys.BIOMETRIC_INVALIDATED] ?: false,
            autoLockTimeoutSeconds = prefs[Keys.AUTO_LOCK_SECONDS] ?: 60,
            lastBackupTimestamp = prefs[Keys.LAST_BACKUP_TS] ?: 0L,
            screenSecurityOverride = prefs[Keys.SCREEN_SECURITY_OVERRIDE],
            requireBiometricForActions = prefs[Keys.REQUIRE_BIOMETRIC_FOR_ACTIONS] ?: true,
            mCostKiB = prefs[Keys.M_COST_KIB] ?: Argon2Params.DEFAULT_M_COST_KIB,
            tCostIterations = prefs[Keys.T_COST] ?: Argon2Params.DEFAULT_T_COST,
            parallelism = prefs[Keys.PARALLELISM] ?: Argon2Params.DEFAULT_PARALLELISM
        )
    }

    suspend fun getMetadata(): VaultSlotMetadata = metadataFlow.first()

    /**
     * Initializes a brand-new vault with a fresh 256-bit random DEK wrapped under Slot A.
     * Caller owns the returned DEK copy and must zeroize it on lock.
     */
    suspend fun initializeNewVault(
        masterPasswordChars: CharArray,
        params: Argon2Params = Argon2Params()
    ): ByteArray {
        val dek = MemoryWipe.randomBytes(32)
        val salt = MemoryWipe.randomBytes(16)
        val kek = kdfEngine.deriveKey(masterPasswordChars, salt, params)
        return try {
            val wrappedDekA = AeadCipher.encrypt(kek, dek, SLOT_A_AAD)
            context.vaultKeySlotDataStore.edit { prefs ->
                prefs[Keys.INITIALIZED] = true
                prefs[Keys.SALT_B64] = encode(salt)
                prefs[Keys.WRAPPED_DEK_A_B64] = encode(wrappedDekA)
                prefs[Keys.M_COST_KIB] = params.mCostKiB
                prefs[Keys.T_COST] = params.tCostIterations
                prefs[Keys.PARALLELISM] = params.parallelism
                prefs[Keys.BIOMETRIC_ENABLED] = false
                prefs[Keys.BIOMETRIC_INVALIDATED] = false
                prefs.remove(Keys.BIOMETRIC_IV_B64)
                prefs.remove(Keys.WRAPPED_DEK_B_B64)
            }
            dek.copyOf()
        } finally {
            MemoryWipe.wipe(kek)
            MemoryWipe.wipe(salt)
            MemoryWipe.wipe(dek)
        }
    }

    /**
     * Unlocks the DEK via Slot A (Master Password).
     * Throws GeneralSecurityException if the master password is incorrect.
     */
    suspend fun unlockWithMasterPassword(masterPasswordChars: CharArray): ByteArray {
        val prefs = context.vaultKeySlotDataStore.data.first()
        val saltB64 = prefs[Keys.SALT_B64]
            ?: throw IllegalStateException("Vault is not initialized")
        val wrappedDekAB64 = prefs[Keys.WRAPPED_DEK_A_B64]
            ?: throw IllegalStateException("Vault Slot A missing")

        val params = Argon2Params(
            mCostKiB = prefs[Keys.M_COST_KIB] ?: Argon2Params.DEFAULT_M_COST_KIB,
            tCostIterations = prefs[Keys.T_COST] ?: Argon2Params.DEFAULT_T_COST,
            parallelism = prefs[Keys.PARALLELISM] ?: Argon2Params.DEFAULT_PARALLELISM
        )
        val salt = decode(saltB64)
        val wrappedDekA = decode(wrappedDekAB64)
        val kek = kdfEngine.deriveKey(masterPasswordChars, salt, params)
        return try {
            AeadCipher.decrypt(kek, wrappedDekA, SLOT_A_AAD)
        } finally {
            MemoryWipe.wipe(kek)
            MemoryWipe.wipe(salt)
        }
    }

    /**
     * Re-wraps the existing DEK in Slot A with a new Master Password without re-encrypting the database.
     */
    suspend fun changeMasterPassword(
        currentPasswordChars: CharArray,
        newPasswordChars: CharArray
    ) {
        val dek = unlockWithMasterPassword(currentPasswordChars)
        val prefs = context.vaultKeySlotDataStore.data.first()
        val params = Argon2Params(
            mCostKiB = prefs[Keys.M_COST_KIB] ?: Argon2Params.DEFAULT_M_COST_KIB,
            tCostIterations = prefs[Keys.T_COST] ?: Argon2Params.DEFAULT_T_COST,
            parallelism = prefs[Keys.PARALLELISM] ?: Argon2Params.DEFAULT_PARALLELISM
        )
        val newSalt = MemoryWipe.randomBytes(16)
        val newKek = kdfEngine.deriveKey(newPasswordChars, newSalt, params)
        try {
            val newWrappedDekA = AeadCipher.encrypt(newKek, dek, SLOT_A_AAD)
            context.vaultKeySlotDataStore.edit { mutable ->
                mutable[Keys.SALT_B64] = encode(newSalt)
                mutable[Keys.WRAPPED_DEK_A_B64] = encode(newWrappedDekA)
            }
        } finally {
            MemoryWipe.wipe(dek)
            MemoryWipe.wipe(newSalt)
            MemoryWipe.wipe(newKek)
        }
    }

    fun prepareBiometricEncryptCipher(): Cipher = biometricKeyManager.createEncryptCipher()

    suspend fun prepareBiometricDecryptCipher(): Cipher {
        val prefs = context.vaultKeySlotDataStore.data.first()
        val ivB64 = prefs[Keys.BIOMETRIC_IV_B64]
            ?: throw IllegalStateException("Biometric slot not enrolled")
        return biometricKeyManager.createDecryptCipher(decode(ivB64))
    }

    suspend fun enrollBiometricSlot(dek: ByteArray, authenticatedEncryptCipher: Cipher) {
        val encrypted = authenticatedEncryptCipher.doFinal(dek)
        val iv = authenticatedEncryptCipher.iv
        context.vaultKeySlotDataStore.edit { prefs ->
            prefs[Keys.BIOMETRIC_ENABLED] = true
            prefs[Keys.BIOMETRIC_INVALIDATED] = false
            prefs[Keys.BIOMETRIC_IV_B64] = encode(iv)
            prefs[Keys.WRAPPED_DEK_B_B64] = encode(encrypted)
        }
    }

    suspend fun unlockWithBiometricCipher(authenticatedDecryptCipher: Cipher): ByteArray {
        val prefs = context.vaultKeySlotDataStore.data.first()
        val wrappedB64 = prefs[Keys.WRAPPED_DEK_B_B64]
            ?: throw GeneralSecurityException("Biometric slot empty")
        return authenticatedDecryptCipher.doFinal(decode(wrappedB64))
    }

    suspend fun disableBiometricSlot(markInvalidated: Boolean = false) {
        biometricKeyManager.deleteKey()
        context.vaultKeySlotDataStore.edit { prefs ->
            prefs[Keys.BIOMETRIC_ENABLED] = false
            prefs[Keys.BIOMETRIC_INVALIDATED] = markInvalidated
            prefs.remove(Keys.BIOMETRIC_IV_B64)
            prefs.remove(Keys.WRAPPED_DEK_B_B64)
        }
    }

    suspend fun setAutoLockTimeoutSeconds(seconds: Int) {
        context.vaultKeySlotDataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCK_SECONDS] = seconds
        }
    }

    suspend fun recordBackupExported(timestampMillis: Long = System.currentTimeMillis()) {
        context.vaultKeySlotDataStore.edit { prefs ->
            prefs[Keys.LAST_BACKUP_TS] = timestampMillis
        }
    }

    suspend fun setScreenSecurityEnabled(enabled: Boolean) {
        context.vaultKeySlotDataStore.edit { prefs ->
            prefs[Keys.SCREEN_SECURITY_OVERRIDE] = enabled
        }
    }

    suspend fun setRequireBiometricForActions(enabled: Boolean) {
        context.vaultKeySlotDataStore.edit { prefs ->
            prefs[Keys.REQUIRE_BIOMETRIC_FOR_ACTIONS] = enabled
        }
    }

    /**
     * Imports a full DEK during backup restore by wrapping it under a user-chosen Master Password.
     */
    suspend fun restoreVaultWithDek(
        dek: ByteArray,
        masterPasswordChars: CharArray,
        params: Argon2Params = Argon2Params()
    ) {
        val salt = MemoryWipe.randomBytes(16)
        val kek = kdfEngine.deriveKey(masterPasswordChars, salt, params)
        try {
            val wrappedDekA = AeadCipher.encrypt(kek, dek, SLOT_A_AAD)
            biometricKeyManager.deleteKey()
            context.vaultKeySlotDataStore.edit { prefs ->
                prefs[Keys.INITIALIZED] = true
                prefs[Keys.SALT_B64] = encode(salt)
                prefs[Keys.WRAPPED_DEK_A_B64] = encode(wrappedDekA)
                prefs[Keys.M_COST_KIB] = params.mCostKiB
                prefs[Keys.T_COST] = params.tCostIterations
                prefs[Keys.PARALLELISM] = params.parallelism
                prefs[Keys.BIOMETRIC_ENABLED] = false
                prefs[Keys.BIOMETRIC_INVALIDATED] = false
                prefs.remove(Keys.BIOMETRIC_IV_B64)
                prefs.remove(Keys.WRAPPED_DEK_B_B64)
            }
        } finally {
            MemoryWipe.wipe(kek)
            MemoryWipe.wipe(salt)
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(b64: String): ByteArray = Base64.decode(b64, Base64.NO_WRAP)

    companion object {
        private val SLOT_A_AAD = "keystone-slot-a-v1".toByteArray(Charsets.UTF_8)
    }
}

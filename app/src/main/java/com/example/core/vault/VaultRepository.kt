package com.example.core.vault

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.room.withTransaction
import com.example.core.crypto.Argon2Params
import com.example.core.crypto.MemoryWipe
import com.example.core.crypto.VaultKeyStore
import com.example.core.crypto.VaultSlotMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import javax.crypto.Cipher

sealed interface VaultUnlockState {
    data object Loading : VaultUnlockState
    data object NeedsOnboarding : VaultUnlockState
    data object Locked : VaultUnlockState
    data object Unlocked : VaultUnlockState
}

/**
 * Central repository owning the unlocked SQLCipher database session, DEK lifecycle,
 * entry CRUD, offline passkey operations, and domain alias management.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VaultRepository(
    private val context: Context,
    val keyStore: VaultKeyStore,
    private val dbProvider: VaultDatabaseProvider = SqlCipherDatabaseProvider()
) {
    private val mutex = Mutex()
    private var activeHandle: VaultDatabaseHandle? = null
    private var activeDatabase: KeystoneDatabase? = null
    private var activeDekBytes: ByteArray? = null

    private val _databaseFlow = MutableStateFlow<KeystoneDatabase?>(null)
    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    val slotMetadata: Flow<VaultSlotMetadata> = keyStore.metadataFlow

    val entriesFlow: Flow<List<VaultEntryEntity>> = _databaseFlow.flatMapLatest { db ->
        db?.vaultEntryDao()?.observeAllEntries() ?: flowOf(emptyList())
    }

    val aliasesFlow: Flow<List<DomainAliasEntity>> = _databaseFlow.flatMapLatest { db ->
        db?.domainAliasDao()?.observeAllAliases() ?: flowOf(emptyList())
    }

    suspend fun createVault(
        masterPasswordChars: CharArray,
        params: Argon2Params = Argon2Params()
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            lockInternalLocked()
            context.deleteDatabase(SqlCipherDatabaseProvider.DB_NAME)
            val dek = keyStore.initializeNewVault(masterPasswordChars, params)
            openDatabaseWithDekLocked(dek)
        }
    }

    suspend fun unlockWithMasterPassword(masterPasswordChars: CharArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    val dek = keyStore.unlockWithMasterPassword(masterPasswordChars)
                    openDatabaseWithDekLocked(dek)
                    Result.success(Unit)
                } catch (e: GeneralSecurityException) {
                    Result.failure(e)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

    suspend fun unlockWithBiometricCipher(decryptCipher: Cipher): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    val dek = keyStore.unlockWithBiometricCipher(decryptCipher)
                    openDatabaseWithDekLocked(dek)
                    Result.success(Unit)
                } catch (e: KeyPermanentlyInvalidatedException) {
                    keyStore.disableBiometricSlot(markInvalidated = true)
                    Result.failure(e)
                } catch (e: GeneralSecurityException) {
                    Result.failure(e)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

    suspend fun enrollBiometricsWithCipher(encryptCipher: Cipher): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val dek = activeDekBytes
                    ?: return@withLock Result.failure(IllegalStateException("Vault is locked"))
                try {
                    keyStore.enrollBiometricSlot(dek, encryptCipher)
                    Result.success(Unit)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

    suspend fun disableBiometrics() = withContext(Dispatchers.IO) {
        keyStore.disableBiometricSlot(markInvalidated = false)
    }

    suspend fun changeMasterPassword(
        currentChars: CharArray,
        newChars: CharArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                keyStore.changeMasterPassword(currentChars, newChars)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun lock() = withContext(Dispatchers.IO) {
        mutex.withLock {
            lockInternalLocked()
        }
    }

    fun lockBlocking() {
        val handle = activeHandle
        val db = activeDatabase
        activeHandle = null
        activeDatabase = null
        _databaseFlow.value = null
        _isUnlocked.value = false
        MemoryWipe.wipe(activeDekBytes)
        activeDekBytes = null
        if (handle != null) {
            handle.closeAndWipe()
        } else {
            runCatching { db?.close() }
        }
    }

    suspend fun upsertEntry(entry: VaultEntryEntity) = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: error("Vault is locked")
        db.vaultEntryDao().upsert(entry.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteEntry(id: String) = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: error("Vault is locked")
        db.vaultEntryDao().deleteById(id)
    }

    suspend fun getEntryById(id: String): VaultEntryEntity? = withContext(Dispatchers.IO) {
        activeDatabase?.vaultEntryDao()?.getById(id)
    }

    suspend fun getAllEntriesOnce(): List<VaultEntryEntity> = withContext(Dispatchers.IO) {
        activeDatabase?.vaultEntryDao()?.getAllEntriesOnce() ?: emptyList()
    }

    suspend fun getAllAliasesOnce(): List<DomainAliasEntity> = withContext(Dispatchers.IO) {
        activeDatabase?.domainAliasDao()?.getAllAliasesOnce() ?: emptyList()
    }

    suspend fun upsertAlias(alias: DomainAliasEntity) = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: error("Vault is locked")
        db.domainAliasDao().upsert(alias)
    }

    suspend fun deleteAlias(id: String) = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: error("Vault is locked")
        db.domainAliasDao().deleteById(id)
    }

    suspend fun linkAutofillTarget(
        entryId: String,
        packageName: String?,
        signingCertSha256: String?,
        webDomain: String?
    ) = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: return@withContext
        val entry = db.vaultEntryDao().getById(entryId) ?: return@withContext
        val cleanDomain = normalizeDomain(webDomain)
        val cleanPkg = packageName?.trim().orEmpty()
        val cleanCert = signingCertSha256?.trim().orEmpty()

        val updatedPackages = VaultEntryEntity.joinCommaList(
            entry.linkedPackages() + listOfNotNull(cleanPkg.takeIf { it.isNotBlank() })
        )
        val updatedCerts = VaultEntryEntity.joinCommaList(
            entry.linkedSigningCerts() + listOfNotNull(cleanCert.takeIf { it.isNotBlank() })
        )
        val updated = entry.copy(
            webDomain = entry.webDomain.ifBlank { cleanDomain },
            appPackageName = updatedPackages,
            appSigningCertSha256 = updatedCerts,
            lastUsedAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        db.vaultEntryDao().upsert(updated)

        if (cleanPkg.isNotBlank() && updated.webDomain.isNotBlank()) {
            db.domainAliasDao().upsert(
                DomainAliasEntity(
                    packageName = cleanPkg,
                    signingCertSha256 = cleanCert,
                    webDomain = normalizeDomain(updated.webDomain)
                )
            )
        }
    }

    suspend fun findMatchingAutofillEntries(
        packageName: String?,
        signingCertSha256: String?,
        webDomain: String?
    ): List<VaultEntryEntity> = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: return@withContext emptyList()
        val all = db.vaultEntryDao().getAllEntriesOnce()
        val aliases = if (!packageName.isNullOrBlank()) {
            db.domainAliasDao().getAliasesForPackage(packageName)
        } else {
            emptyList()
        }
        val normalizedWebHost = normalizeDomain(webDomain)
        val aliasedDomains = aliases
            .filter {
                signingCertSha256.isNullOrBlank() ||
                    it.signingCertSha256.isBlank() ||
                    it.signingCertSha256.equals(signingCertSha256, ignoreCase = true)
            }
            .map { normalizeDomain(it.webDomain) }
            .filter { it.isNotBlank() }
            .toSet()

        all.filter { entry ->
            if (entry.entryType() == VaultEntryType.NOTE || entry.entryType() == VaultEntryType.SECRET) {
                return@filter false
            }
            val entryDomain = normalizeDomain(entry.webDomain)
            val webMatch = normalizedWebHost.isNotBlank() && entryDomain.isNotBlank() &&
                domainsMatch(entryDomain, normalizedWebHost)
            val entryPackages = entry.linkedPackages()
            val entryCerts = entry.linkedSigningCerts()
            val certMatches = entryCerts.isEmpty() ||
                signingCertSha256.isNullOrBlank() ||
                entryPackages.size > entryCerts.size ||
                entryCerts.any { it.equals(signingCertSha256, ignoreCase = true) }
            val appMatch = !packageName.isNullOrBlank() &&
                entryPackages.any { it == packageName.trim() } &&
                certMatches
            val aliasMatch = entryDomain.isNotBlank() && entryDomain in aliasedDomains
            webMatch || appMatch || aliasMatch
        }.sortedWith(
            compareByDescending<VaultEntryEntity> { it.lastUsedAt }
                .thenByDescending { it.favorite }
                .thenByDescending { it.updatedAt }
        )
    }

    suspend fun findAllAutofillCapableEntries(): List<VaultEntryEntity> = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: return@withContext emptyList()
        db.vaultEntryDao().getAllEntriesOnce().filter { entry ->
            entry.entryType() != VaultEntryType.NOTE &&
                entry.entryType() != VaultEntryType.SECRET &&
                (entry.username.isNotBlank() || entry.password.isNotBlank() || entry.hasTotp())
        }
    }

    suspend fun findPasskeysForRpId(rpId: String): List<VaultEntryEntity> = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: return@withContext emptyList()
        db.vaultEntryDao().getPasskeysByRpId(rpId)
    }

    suspend fun createAndStorePasskey(
        rpId: String,
        rpName: String,
        userIdB64Url: String,
        username: String,
        challengeB64Url: String?,
        clientDataHash: ByteArray?,
        origin: String,
        packageName: String?,
        signingCertSha256: String?
    ): Pair<VaultEntryEntity, CreatedPasskeyMaterial> = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: error("Vault is locked")
        val material = PasskeyCryptoEngine.createPasskey(
            rpId = rpId,
            challengeB64Url = challengeB64Url,
            clientDataHash = clientDataHash,
            origin = origin
        )
        val entry = VaultEntryEntity(
            type = VaultEntryType.PASSKEY.name,
            title = rpName.ifBlank { rpId },
            username = username,
            webDomain = rpId,
            appPackageName = packageName.orEmpty(),
            appSigningCertSha256 = signingCertSha256.orEmpty(),
            passkeyRpId = rpId,
            passkeyUserId = userIdB64Url,
            passkeyCredentialId = material.credentialIdB64Url,
            passkeyPrivateKeyDerB64 = material.privateKeyDerB64,
            passkeyPublicKeyCoseB64 = material.publicKeyCoseB64,
            passkeySignCount = 1L
        )
        db.vaultEntryDao().upsert(entry)
        entry to material
    }

    suspend fun signPasskeyAssertion(
        entryId: String,
        challengeB64Url: String?,
        clientDataHash: ByteArray?,
        origin: String
    ): SignedPasskeyAssertion = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: error("Vault is locked")
        val entry = db.vaultEntryDao().getById(entryId)
            ?: error("Passkey entry not found")
        val signed = PasskeyCryptoEngine.signAssertion(
            entry = entry,
            challengeB64Url = challengeB64Url,
            clientDataHash = clientDataHash,
            origin = origin
        )
        db.vaultEntryDao().upsert(
            entry.copy(
                passkeySignCount = signed.updatedSignCount,
                lastUsedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )
        signed
    }

    suspend fun exportPayload(): VaultBackupPayload = withContext(Dispatchers.IO) {
        val db = activeDatabase ?: error("Vault is locked")
        VaultBackupPayload(
            formatVersion = 1,
            exportedAtMillis = System.currentTimeMillis(),
            entries = db.vaultEntryDao().getAllEntriesOnce(),
            aliases = db.domainAliasDao().getAllAliasesOnce()
        )
    }

    suspend fun importPayload(payload: VaultBackupPayload, replaceExisting: Boolean): Int =
        withContext(Dispatchers.IO) {
            val db = activeDatabase ?: error("Vault is locked")
            db.withTransaction {
                if (replaceExisting) {
                    db.vaultEntryDao().deleteAll()
                    db.domainAliasDao().deleteAll()
                }
                db.vaultEntryDao().upsertAll(payload.entries)
                db.domainAliasDao().upsertAll(payload.aliases)
            }
            payload.entries.size
        }

    suspend fun markEntryUsed(id: String) = withContext(Dispatchers.IO) {
        activeDatabase?.vaultEntryDao()?.markUsed(id)
    }

    private fun openDatabaseWithDekLocked(dek: ByteArray) {
        lockInternalLocked()
        val handle = dbProvider.openDatabase(context, dek)
        activeHandle = handle
        activeDatabase = handle.database
        activeDekBytes = dek
        _databaseFlow.value = handle.database
        _isUnlocked.value = true
    }

    private fun lockInternalLocked() {
        val handle = activeHandle
        val db = activeDatabase
        activeHandle = null
        activeDatabase = null
        _databaseFlow.value = null
        _isUnlocked.value = false
        MemoryWipe.wipe(activeDekBytes)
        activeDekBytes = null
        if (handle != null) {
            handle.closeAndWipe()
        } else {
            runCatching { db?.close() }
        }
    }

    companion object {
        fun normalizeDomain(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            return raw.trim()
                .lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore("#")
                .substringBefore(":")
                .removePrefix("www.")
        }

        fun domainsMatch(entryDomain: String, targetDomain: String): Boolean {
            if (entryDomain.isBlank() || targetDomain.isBlank()) return false
            if (entryDomain == targetDomain) return true
            if (targetDomain.endsWith(".$entryDomain")) return true
            if (entryDomain.endsWith(".$targetDomain")) return true
            // Match shared registrable domain (e.g., accounts.github.com vs gist.github.com)
            val entryParts = entryDomain.split(".")
            val targetParts = targetDomain.split(".")
            if (entryParts.size >= 2 && targetParts.size >= 2) {
                val entryBase = entryParts.takeLast(2).joinToString(".")
                val targetBase = targetParts.takeLast(2).joinToString(".")
                if (entryBase == targetBase && entryBase.length >= 4 && !COMMON_SECOND_LEVEL_TLDS.contains(entryBase)) {
                    return true
                }
            }
            return false
        }

        private val COMMON_SECOND_LEVEL_TLDS = setOf(
            "co.uk", "org.uk", "ac.uk", "com.au", "net.au", "co.jp", "co.kr", "com.br", "co.in"
        )
    }
}

package com.example.feature.vault

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.biometric.AutoLockSessionManager
import com.example.core.biometric.ClipboardCountdownState
import com.example.core.biometric.SecureClipboardHelper
import com.example.core.crypto.Argon2KeyDerivationEngine
import com.example.core.crypto.KdfBenchmarkResult
import com.example.core.crypto.MemoryWipe
import com.example.core.crypto.PasswordGenerator
import com.example.core.crypto.PasswordOptions
import com.example.core.crypto.VaultSlotMetadata
import com.example.core.vault.DomainAliasEntity
import com.example.core.vault.VaultEntryEntity
import com.example.core.vault.VaultEntryType
import com.example.core.vault.VaultRepository
import com.example.core.vault.VaultUnlockState
import com.example.core.vault.backup.BackupFormatException
import com.example.core.vault.backup.EncryptedBackupManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import javax.crypto.Cipher

enum class VaultCategoryFilter(val label: String) {
    ALL("All"),
    LOGINS("Logins"),
    SECRETS("Secrets"),
    PASSKEYS("Passkeys"),
    TOTP("TOTP"),
    NOTES("Notes")
}

class VaultViewModel(
    private val repository: VaultRepository,
    private val autoLockManager: AutoLockSessionManager,
    private val clipboardHelper: SecureClipboardHelper,
    private val backupManager: EncryptedBackupManager,
    private val kdfEngine: Argon2KeyDerivationEngine
) : ViewModel() {

    val slotMetadata: StateFlow<VaultSlotMetadata?> = repository.slotMetadata
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val unlockState: StateFlow<VaultUnlockState> = combine(
        slotMetadata,
        repository.isUnlocked
    ) { meta, unlocked ->
        when {
            meta == null -> VaultUnlockState.Loading
            !meta.isInitialized -> VaultUnlockState.NeedsOnboarding
            unlocked -> VaultUnlockState.Unlocked
            else -> VaultUnlockState.Locked
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VaultUnlockState.Loading)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _categoryFilter = MutableStateFlow(VaultCategoryFilter.ALL)
    val categoryFilter: StateFlow<VaultCategoryFilter> = _categoryFilter.asStateFlow()

    private val allEntries: StateFlow<List<VaultEntryEntity>> = repository.entriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredEntries: StateFlow<List<VaultEntryEntity>> = combine(
        allEntries,
        _searchQuery,
        _categoryFilter
    ) { entries, query, filter ->
        val q = query.trim().lowercase()
        entries.filter { entry ->
            val matchesFilter = when (filter) {
                VaultCategoryFilter.ALL -> true
                VaultCategoryFilter.LOGINS -> entry.entryType() == VaultEntryType.LOGIN
                VaultCategoryFilter.SECRETS -> entry.entryType() == VaultEntryType.SECRET || entry.hasSecret()
                VaultCategoryFilter.PASSKEYS -> entry.entryType() == VaultEntryType.PASSKEY || entry.hasPasskey()
                VaultCategoryFilter.TOTP -> entry.hasTotp()
                VaultCategoryFilter.NOTES -> entry.entryType() == VaultEntryType.NOTE
            }
            val matchesQuery = q.isEmpty() ||
                entry.title.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aliases: StateFlow<List<DomainAliasEntity>> = repository.aliasesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clipboardCountdown: StateFlow<ClipboardCountdownState?> = clipboardHelper.countdown

    val autoLockRemainingSeconds: StateFlow<Int?> = autoLockManager.remainingSeconds

    val autoLockPaused: StateFlow<Boolean> = autoLockManager.isPaused

    val epochSeconds: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis() / 1000L)
            delay(1000L)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), System.currentTimeMillis() / 1000L)

    private val _generatorOptions = MutableStateFlow(PasswordOptions())
    val generatorOptions: StateFlow<PasswordOptions> = _generatorOptions.asStateFlow()

    private val _generatedPassword = MutableStateFlow(PasswordGenerator.generate(PasswordOptions()))
    val generatedPassword: StateFlow<String> = _generatedPassword.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _benchmarkResult = MutableStateFlow<KdfBenchmarkResult?>(null)
    val benchmarkResult: StateFlow<KdfBenchmarkResult?> = _benchmarkResult.asStateFlow()

    fun beginExternalFlow() {
        autoLockManager.beginExternalFlow()
    }

    fun endExternalFlow() {
        autoLockManager.endExternalFlow()
    }

    fun setAutoLockPaused(paused: Boolean) {
        autoLockManager.setPaused(paused)
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        autoLockManager.onUserInteraction()
    }

    fun setCategoryFilter(filter: VaultCategoryFilter) {
        _categoryFilter.value = filter
        autoLockManager.onUserInteraction()
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun createVault(masterPasswordChars: CharArray, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            try {
                repository.createVault(masterPasswordChars)
                autoLockManager.onAppForegrounded()
                onSuccess()
            } catch (e: Exception) {
                _authError.value = e.message ?: "Unable to initialize encrypted vault"
            } finally {
                MemoryWipe.wipe(masterPasswordChars)
                _isBusy.value = false
            }
        }
    }

    fun unlockWithMasterPassword(masterPasswordChars: CharArray) {
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            val result = repository.unlockWithMasterPassword(masterPasswordChars)
            MemoryWipe.wipe(masterPasswordChars)
            _isBusy.value = false
            if (result.isSuccess) {
                autoLockManager.onAppForegrounded()
            } else {
                _authError.value = "Incorrect master password"
            }
        }
    }

    fun prepareBiometricEncryptCipher(): Result<Cipher> =
        runCatching { repository.keyStore.prepareBiometricEncryptCipher() }

    suspend fun prepareBiometricDecryptCipher(): Result<Cipher> =
        runCatching { repository.keyStore.prepareBiometricDecryptCipher() }

    fun enrollBiometrics(authenticatedEncryptCipher: Cipher) {
        viewModelScope.launch {
            val res = repository.enrollBiometricsWithCipher(authenticatedEncryptCipher)
            _statusMessage.value = if (res.isSuccess) {
                "Biometric unlock enabled"
            } else {
                res.exceptionOrNull()?.message ?: "Could not enable biometric unlock"
            }
        }
    }

    fun unlockWithBiometrics(authenticatedDecryptCipher: Cipher) {
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            val res = repository.unlockWithBiometricCipher(authenticatedDecryptCipher)
            _isBusy.value = false
            if (res.isSuccess) {
                autoLockManager.onAppForegrounded()
            } else {
                _authError.value =
                    "Biometrics changed on this device. Unlock with your master password to re-enable."
            }
        }
    }

    fun disableBiometrics() {
        viewModelScope.launch {
            repository.disableBiometrics()
            _statusMessage.value = "Biometric unlock disabled"
        }
    }

    fun lockVault() {
        viewModelScope.launch {
            clipboardHelper.clearNow()
            autoLockManager.onVaultLocked()
            repository.lock()
        }
    }

    fun resetAutoLockTimer() {
        autoLockManager.onUserInteraction()
    }

    fun setAutoLockTimeout(seconds: Int) {
        viewModelScope.launch {
            repository.keyStore.setAutoLockTimeoutSeconds(seconds)
            autoLockManager.onTimeoutUpdated(seconds)
        }
    }

    fun setScreenSecurityEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.keyStore.setScreenSecurityEnabled(enabled)
            autoLockManager.onUserInteraction()
        }
    }

    fun setRequireBiometricForActions(enabled: Boolean) {
        viewModelScope.launch {
            repository.keyStore.setRequireBiometricForActions(enabled)
            autoLockManager.onUserInteraction()
        }
    }

    suspend fun verifyMasterPasswordForAction(masterPasswordChars: CharArray): Boolean {
        return try {
            val dek = repository.keyStore.unlockWithMasterPassword(masterPasswordChars)
            MemoryWipe.wipe(dek)
            autoLockManager.onUserInteraction()
            true
        } catch (_: Exception) {
            false
        } finally {
            MemoryWipe.wipe(masterPasswordChars)
        }
    }

    fun changeMasterPassword(
        currentChars: CharArray,
        newChars: CharArray,
        onComplete: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.changeMasterPassword(currentChars, newChars)
            MemoryWipe.wipe(currentChars)
            MemoryWipe.wipe(newChars)
            _isBusy.value = false
            if (res.isSuccess) {
                onComplete(true, "Master password updated")
            } else {
                onComplete(false, "Current master password is incorrect")
            }
        }
    }

    fun upsertEntry(entry: VaultEntryEntity, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repository.upsertEntry(entry)
            autoLockManager.onUserInteraction()
            onSaved()
        }
    }

    fun deleteEntry(id: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteEntry(id)
            autoLockManager.onUserInteraction()
            onDeleted()
        }
    }

    fun getEntrySnapshot(id: String): VaultEntryEntity? =
        allEntries.value.firstOrNull { it.id == id }

    fun addDomainAlias(packageName: String, signingCertSha256: String, webDomain: String) {
        viewModelScope.launch {
            val cleanDomain = VaultRepository.normalizeDomain(webDomain)
            if (packageName.isBlank() || cleanDomain.isBlank()) return@launch
            repository.upsertAlias(
                DomainAliasEntity(
                    packageName = packageName.trim(),
                    signingCertSha256 = signingCertSha256.trim(),
                    webDomain = cleanDomain
                )
            )
            _statusMessage.value = "Linked $packageName to $cleanDomain"
        }
    }

    fun deleteAlias(id: String) {
        viewModelScope.launch {
            repository.deleteAlias(id)
        }
    }

    fun copySensitive(label: String, secret: String) {
        if (secret.isBlank()) return
        clipboardHelper.copySensitive(label, secret, ttlSeconds = 30)
        autoLockManager.onUserInteraction()
    }

    fun clearClipboardNow() {
        clipboardHelper.clearNow()
    }

    fun updateGeneratorOptions(options: PasswordOptions) {
        _generatorOptions.value = options
        _generatedPassword.value = PasswordGenerator.generate(options)
        autoLockManager.onUserInteraction()
    }

    fun regeneratePassword() {
        _generatedPassword.value = PasswordGenerator.generate(_generatorOptions.value)
        autoLockManager.onUserInteraction()
    }

    fun runArgon2Benchmark() {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.Default) {
                kdfEngine.benchmarkOptimalParams()
            }
            _benchmarkResult.value = result
            _isBusy.value = false
        }
    }

    fun exportEncryptedBackup(uri: Uri, backupPasswordChars: CharArray) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val payload = repository.exportPayload()
                val res = backupManager.exportToUri(uri, payload, backupPasswordChars)
                res.onSuccess {
                    repository.keyStore.recordBackupExported()
                    autoLockManager.onUserInteraction()
                    _statusMessage.value = "Backup exported (${payload.entries.size} items)"
                }.onFailure { err ->
                    _statusMessage.value = err.message ?: "Could not save backup file"
                }
            } catch (e: Exception) {
                _statusMessage.value = e.message ?: "Could not export backup"
            } finally {
                MemoryWipe.wipe(backupPasswordChars)
                _isBusy.value = false
            }
        }
    }

    fun importEncryptedBackup(
        uri: Uri,
        backupPasswordChars: CharArray,
        replaceExisting: Boolean
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = backupManager.importFromUri(uri, backupPasswordChars)
                res.onSuccess { payload ->
                    val count = repository.importPayload(payload, replaceExisting)
                    autoLockManager.onUserInteraction()
                    _statusMessage.value = "Restored $count vault items"
                }.onFailure { err ->
                    _statusMessage.value = when (err) {
                        is BackupFormatException -> err.message
                        is GeneralSecurityException -> "Wrong backup passphrase"
                        else -> err.message ?: "Could not restore backup file"
                    }
                }
            } catch (e: Exception) {
                _statusMessage.value = e.message ?: "Could not restore backup"
            } finally {
                MemoryWipe.wipe(backupPasswordChars)
                _isBusy.value = false
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VaultViewModel(
                repository = container.vaultRepository,
                autoLockManager = container.autoLockManager,
                clipboardHelper = container.clipboardHelper,
                backupManager = container.backupManager,
                kdfEngine = container.kdfEngine
            ) as T
        }
    }
}

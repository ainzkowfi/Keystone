package com.example

import android.app.Application
import android.content.Context
import com.example.core.biometric.AutoLockSessionManager
import com.example.core.biometric.SecureClipboardHelper
import com.example.core.crypto.Argon2KeyDerivationEngine
import com.example.core.crypto.KeystoreBiometricKeyManager
import com.example.core.crypto.VaultKeyStore
import com.example.core.vault.SqlCipherDatabaseProvider
import com.example.core.vault.VaultRepository
import com.example.core.vault.backup.BackupReminderWorker
import com.example.core.vault.backup.EncryptedBackupManager

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val kdfEngine = Argon2KeyDerivationEngine()
    val keyStore = VaultKeyStore(
        context = appContext,
        kdfEngine = kdfEngine,
        biometricKeyManager = KeystoreBiometricKeyManager()
    )
    val vaultRepository = VaultRepository(
        context = appContext,
        keyStore = keyStore,
        dbProvider = SqlCipherDatabaseProvider()
    )
    val autoLockManager = AutoLockSessionManager(appContext, vaultRepository)
    val clipboardHelper = SecureClipboardHelper(appContext)
    val backupManager = EncryptedBackupManager(appContext, kdfEngine)
}

class KeystoneApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.autoLockManager.registerScreenOffLock()
        runCatching { BackupReminderWorker.scheduleWeekly(this) }
    }
}

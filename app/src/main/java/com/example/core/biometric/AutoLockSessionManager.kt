package com.example.core.biometric

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.example.core.vault.VaultRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Enforces automatic vault locking and DEK zeroization on:
 * - Screen off (`ACTION_SCREEN_OFF`)
 * - App backgrounding (respecting configurable timeout, while preserving session across
 *   system SAF file pickers / biometric / settings flows or active credential editing)
 * - Inactivity while unlocked, exposing a live 1-second countdown (`remainingSeconds`)
 */
class AutoLockSessionManager(
    private val context: Context,
    private val vaultRepository: VaultRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timeoutJob: Job? = null
    private var screenOffRegistered = false
    private var cachedTimeoutSeconds: Int = 60
    private var lastResetRealtimeMs: Long = 0L

    @Volatile
    private var externalFlowActive: Boolean = false

    private val _remainingSeconds = MutableStateFlow<Int?>(null)
    val remainingSeconds: StateFlow<Int?> = _remainingSeconds.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                externalFlowActive = false
                _isPaused.value = false
                stopTimer()
                vaultRepository.lockBlocking()
            }
        }
    }

    fun registerScreenOffLock() {
        if (screenOffRegistered) return
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        context.applicationContext.registerReceiver(screenOffReceiver, filter)
        screenOffRegistered = true
    }

    /**
     * Prevents immediate lock-on-background while a system SAF file picker,
     * biometric prompt, or Android system settings sheet is in front of Keystone.
     */
    fun beginExternalFlow() {
        externalFlowActive = true
    }

    fun endExternalFlow() {
        externalFlowActive = false
        if (vaultRepository.isUnlocked.value && !_isPaused.value) {
            onUserInteraction()
        }
    }

    fun setPaused(paused: Boolean) {
        if (_isPaused.value == paused) return
        _isPaused.value = paused
        if (paused) {
            timeoutJob?.cancel()
            timeoutJob = null
        } else {
            lastResetRealtimeMs = 0L
            if (vaultRepository.isUnlocked.value) {
                restartCountdownFromStoredTimeout()
            }
        }
    }

    fun onUserInteraction() {
        if (_isPaused.value || !vaultRepository.isUnlocked.value) return
        val now = System.nanoTime() / 1_000_000L
        if (now - lastResetRealtimeMs < 250L && timeoutJob?.isActive == true) {
            if (cachedTimeoutSeconds > 0) {
                _remainingSeconds.value = cachedTimeoutSeconds
            }
            return
        }
        lastResetRealtimeMs = now
        restartCountdownFromStoredTimeout()
    }

    fun onAppForegrounded() {
        externalFlowActive = false
        if (!vaultRepository.isUnlocked.value) {
            _isPaused.value = false
            stopTimer()
            return
        }
        if (_isPaused.value) {
            timeoutJob?.cancel()
            timeoutJob = null
            return
        }
        lastResetRealtimeMs = 0L
        restartCountdownFromStoredTimeout()
    }

    fun onTimeoutUpdated(newTimeoutSeconds: Int) {
        cachedTimeoutSeconds = newTimeoutSeconds
        if (!vaultRepository.isUnlocked.value) {
            stopTimer()
            return
        }
        if (_isPaused.value) {
            if (newTimeoutSeconds <= 0) {
                _remainingSeconds.value = null
            } else {
                _remainingSeconds.value = newTimeoutSeconds
            }
            return
        }
        lastResetRealtimeMs = 0L
        startCountdown(newTimeoutSeconds)
    }

    fun onVaultLocked() {
        externalFlowActive = false
        _isPaused.value = false
        stopTimer()
    }

    fun onAppBackgrounded() {
        if (!vaultRepository.isUnlocked.value) return
        if (externalFlowActive || _isPaused.value) {
            // Keep the vault open while user selects a backup file or is adding/editing credentials
            return
        }
        scope.launch {
            val timeoutSec = vaultRepository.slotMetadata.first().autoLockTimeoutSeconds
            cachedTimeoutSeconds = timeoutSec
            if (timeoutSec <= 0) {
                stopTimer()
                vaultRepository.lock()
            } else {
                startCountdown(timeoutSec)
            }
        }
    }

    private fun restartCountdownFromStoredTimeout() {
        scope.launch {
            val timeoutSec = vaultRepository.slotMetadata.first().autoLockTimeoutSeconds
            cachedTimeoutSeconds = timeoutSec
            if (_isPaused.value) {
                _remainingSeconds.value = if (timeoutSec > 0) timeoutSec else null
                return@launch
            }
            startCountdown(timeoutSec)
        }
    }

    private fun startCountdown(timeoutSec: Int) {
        timeoutJob?.cancel()
        if (timeoutSec <= 0 || !vaultRepository.isUnlocked.value) {
            _remainingSeconds.value = null
            return
        }
        _remainingSeconds.value = timeoutSec
        timeoutJob = scope.launch {
            for (sec in timeoutSec downTo 1) {
                if (!vaultRepository.isUnlocked.value || _isPaused.value) {
                    if (!vaultRepository.isUnlocked.value) {
                        _remainingSeconds.value = null
                    }
                    return@launch
                }
                _remainingSeconds.value = sec
                delay(1000L)
            }
            _remainingSeconds.value = 0
            vaultRepository.lock()
        }
    }

    private fun stopTimer() {
        timeoutJob?.cancel()
        timeoutJob = null
        _remainingSeconds.value = null
    }
}

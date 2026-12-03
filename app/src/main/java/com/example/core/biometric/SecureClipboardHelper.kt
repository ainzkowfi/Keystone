package com.example.core.biometric

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ClipboardCountdownState(
    val label: String,
    val remainingSeconds: Int
)

/**
 * Copies secrets with `ClipDescription.EXTRA_IS_SENSITIVE` (Android 13+) and
 * automatically wipes the system clipboard after 30 seconds.
 */
class SecureClipboardHelper(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clearJob: Job? = null

    private val _countdown = MutableStateFlow<ClipboardCountdownState?>(null)
    val countdown: StateFlow<ClipboardCountdownState?> = _countdown.asStateFlow()

    fun copySensitive(label: String, secret: String, ttlSeconds: Int = 30) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, secret).apply {
            description.extras = PersistableBundle().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                } else {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
        }
        clipboard.setPrimaryClip(clip)

        clearJob?.cancel()
        clearJob = scope.launch {
            for (sec in ttlSeconds downTo 1) {
                _countdown.value = ClipboardCountdownState(label = label, remainingSeconds = sec)
                delay(1000L)
            }
            clearNow()
        }
    }

    fun clearNow() {
        clearJob?.cancel()
        clearJob = null
        _countdown.value = null
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboard.clearPrimaryClip()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
}

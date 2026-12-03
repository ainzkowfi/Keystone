package com.example.feature.vault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.core.biometric.BiometricPromptHelper
import com.example.ui.theme.MonospaceTerminalLabelStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

private const val HACKER_ASCII_CHARSET =
    "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz!@#\$%^&*?~+=<>[]{}|/\\"

@Composable
fun HackerAsciiCipherText(
    seedKey: String,
    modifier: Modifier = Modifier,
    length: Int = 22,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    style: TextStyle = MonospaceTerminalLabelStyle
) {
    val reduceMotion = rememberReduceMotion()
    var cipherText by remember(seedKey, length) {
        val initialRng = Random(seedKey.hashCode())
        mutableStateOf(
            buildString(length) {
                repeat(length) {
                    append(HACKER_ASCII_CHARSET[initialRng.nextInt(HACKER_ASCII_CHARSET.length)])
                }
            }
        )
    }

    LaunchedEffect(seedKey, length, reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        val rng = Random(seedKey.hashCode() xor System.nanoTime().toInt())
        val buffer = cipherText.toCharArray()
        while (true) {
            delay(90L)
            val mutations = rng.nextInt(2, 6).coerceAtMost(buffer.size)
            repeat(mutations) {
                val idx = rng.nextInt(buffer.size)
                buffer[idx] = HACKER_ASCII_CHARSET[rng.nextInt(HACKER_ASCII_CHARSET.length)]
            }
            cipherText = String(buffer)
        }
    }

    Text(
        text = cipherText,
        style = style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier
    )
}

@Composable
fun AutoLockTimerChip(
    remainingSeconds: Int?,
    onResetClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false
) {
    val view = LocalView.current
    val label = when {
        isPaused -> "PAUSED"
        remainingSeconds == null -> "ON EXIT"
        else -> {
            val mins = remainingSeconds / 60
            val secs = remainingSeconds % 60
            "%d:%02d".format(mins, secs)
        }
    }

    val isUrgent = !isPaused && remainingSeconds != null && remainingSeconds <= 10
    Surface(
        onClick = {
            TerminalHaptics.tick(view)
            onResetClick()
        },
        shape = CircleShape,
        color = when {
            isPaused -> MaterialTheme.colorScheme.secondaryContainer
            isUrgent -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isUrgent) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier.testTag("autolock_timer_chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isPaused) Icons.Rounded.Pause else Icons.Rounded.Timer,
                contentDescription = if (isPaused) "Auto-lock timer paused" else "Auto-lock timer",
                tint = when {
                    isPaused -> MaterialTheme.colorScheme.onSecondaryContainer
                    isUrgent -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MonospaceTerminalLabelStyle,
                color = when {
                    isPaused -> MaterialTheme.colorScheme.onSecondaryContainer
                    isUrgent -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}

class ActionGateState(
    private val requireVerification: Boolean,
    private val activity: FragmentActivity?,
    private val view: android.view.View,
    private val onVerifyMasterPassword: suspend (CharArray) -> Boolean,
    private val onResetTimer: () -> Unit
) {
    var pendingPasswordPrompt by mutableStateOf<Pair<String, () -> Unit>?>(null)
        private set

    fun runProtectedAction(
        actionTitle: String,
        actionSubtitle: String,
        action: () -> Unit
    ) {
        onResetTimer()
        if (!requireVerification) {
            action()
            return
        }
        val hostActivity = activity
        if (hostActivity == null) {
            pendingPasswordPrompt = actionTitle to action
            return
        }
        BiometricPromptHelper.authenticateForAction(
            activity = hostActivity,
            title = actionTitle,
            subtitle = actionSubtitle,
            onSuccess = {
                TerminalHaptics.confirm(view)
                onResetTimer()
                action()
            },
            onFallbackToPassword = {
                pendingPasswordPrompt = actionTitle to action
            }
        )
    }

    fun dismissPrompt() {
        pendingPasswordPrompt = null
    }

    suspend fun confirmWithPassword(passwordChars: CharArray): Boolean {
        val ok = onVerifyMasterPassword(passwordChars)
        if (ok) {
            TerminalHaptics.confirm(view)
            val callback = pendingPasswordPrompt?.second
            pendingPasswordPrompt = null
            onResetTimer()
            callback?.invoke()
        } else {
            TerminalHaptics.reject(view)
        }
        return ok
    }
}

@Composable
fun rememberActionGateState(
    requireVerification: Boolean,
    onVerifyMasterPassword: suspend (CharArray) -> Boolean,
    onResetTimer: () -> Unit
): ActionGateState {
    val activity = LocalContext.current as? FragmentActivity
    val view = LocalView.current
    val gate = remember(requireVerification, activity, view) {
        ActionGateState(
            requireVerification = requireVerification,
            activity = activity,
            view = view,
            onVerifyMasterPassword = onVerifyMasterPassword,
            onResetTimer = onResetTimer
        )
    }
    ActionPasswordVerificationDialog(gate = gate)
    return gate
}

@Composable
private fun ActionPasswordVerificationDialog(gate: ActionGateState) {
    val pending = gate.pendingPasswordPrompt ?: return
    val scope = rememberCoroutineScope()
    var password by remember(pending) { mutableStateOf("") }
    var errorMsg by remember(pending) { mutableStateOf<String?>(null) }
    var checking by remember(pending) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!checking) gate.dismissPrompt() },
        shape = RoundedCornerShape(12.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = pending.first,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Confirm your master password to continue.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        errorMsg = null
                    },
                    label = { Text("Master password") },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (password.isNotEmpty() && !checking) {
                                checking = true
                                val chars = password.toCharArray()
                                scope.launch {
                                    val ok = gate.confirmWithPassword(chars)
                                    checking = false
                                    if (!ok) {
                                        errorMsg = "Incorrect master password"
                                    } else {
                                        password = ""
                                    }
                                }
                            }
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("action_verify_password_input")
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = password.isNotEmpty() && !checking,
                onClick = {
                    checking = true
                    val chars = password.toCharArray()
                    scope.launch {
                        val ok = gate.confirmWithPassword(chars)
                        checking = false
                        if (!ok) {
                            errorMsg = "Incorrect master password"
                        } else {
                            password = ""
                        }
                    }
                },
                modifier = Modifier.testTag("action_verify_confirm_button")
            ) {
                Text("Verify")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !checking,
                onClick = {
                    password = ""
                    gate.dismissPrompt()
                }
            ) {
                Text("Cancel")
            }
        }
    )
}

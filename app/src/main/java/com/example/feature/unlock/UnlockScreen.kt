package com.example.feature.unlock

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.biometric.BiometricPromptHelper
import com.example.core.crypto.VaultSlotMetadata
import com.example.feature.vault.TerminalHaptics
import com.example.feature.vault.VaultViewModel
import com.example.feature.vault.rememberReduceMotion
import com.example.ui.theme.MonospacePasswordStyle
import com.example.ui.theme.MonospaceTerminalLabelStyle
import kotlinx.coroutines.launch

@Composable
fun UnlockScreen(
    viewModel: VaultViewModel,
    metadata: VaultSlotMetadata?,
    isBusy: Boolean,
    errorMessage: String?
) {
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var biometricPromptedOnce by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val reduceMotion = rememberReduceMotion()
    val shakeOffset = remember { Animatable(0f) }

    var availability by remember { mutableStateOf(BiometricPromptHelper.checkAvailability(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                availability = BiometricPromptHelper.checkAvailability(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val canUseBiometrics = metadata?.biometricEnabled == true &&
        availability == BiometricPromptHelper.Availability.AVAILABLE

    LaunchedEffect(errorMessage) {
        if (!errorMessage.isNullOrBlank()) {
            TerminalHaptics.reject(view)
            if (!reduceMotion) {
                val offsets = listOf(12f, -12f, 8f, -8f, 4f, 0f)
                for (target in offsets) {
                    shakeOffset.animateTo(
                        targetValue = target,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessHigh
                        )
                    )
                }
            }
        }
    }

    fun launchBiometricPrompt() {
        val activity = context as? FragmentActivity ?: return
        scope.launch {
            viewModel.prepareBiometricDecryptCipher().onSuccess { cipher ->
                BiometricPromptHelper.authenticateWithCipher(
                    activity = activity,
                    cipher = cipher,
                    title = "Unlock Keystone",
                    subtitle = "Verify biometrics to open your vault",
                    negativeButtonText = "Use Master Password",
                    onSuccess = { authedCipher ->
                        TerminalHaptics.confirm(view)
                        viewModel.unlockWithBiometrics(authedCipher)
                    },
                    onError = { /* User can fall back to master password */ }
                )
            }.onFailure {
                viewModel.disableBiometrics()
            }
        }
    }

    LaunchedEffect(canUseBiometrics) {
        if (canUseBiometrics && !biometricPromptedOnce) {
            biometricPromptedOnce = true
            launchBiometricPrompt()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .offset { IntOffset(shakeOffset.value.dp.roundToPx(), 0) },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = if (canUseBiometrics) Icons.Rounded.Fingerprint else Icons.Rounded.Lock,
                        contentDescription = "Vault locked",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "LOCKED VAULT",
                        style = MonospaceTerminalLabelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.unlock_title),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center
                    )

                    if (metadata?.biometricInvalidated == true) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.unlock_error_biometric_invalidated),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    if (canUseBiometrics) {
                        Button(
                            onClick = { launchBiometricPrompt() },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("biometric_unlock_button")
                        ) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.unlock_biometric_button),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.outline
                            )
                            Text(
                                text = "OR",
                                style = MonospaceTerminalLabelStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            viewModel.clearAuthError()
                        },
                        label = { Text(stringResource(R.string.unlock_master_password_label)) },
                        singleLine = true,
                        textStyle = MonospacePasswordStyle,
                        shape = RoundedCornerShape(8.dp),
                        isError = !errorMessage.isNullOrBlank(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background
                        ),
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (password.isNotEmpty() && !isBusy) {
                                    val chars = password.toCharArray()
                                    password = ""
                                    viewModel.unlockWithMasterPassword(chars)
                                }
                            }
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = { visible = !visible },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (visible) "Hide master password" else "Show master password"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unlock_master_password_input")
                    )

                    if (!errorMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("unlock_error_text")
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (canUseBiometrics) {
                        OutlinedButton(
                            onClick = {
                                val chars = password.toCharArray()
                                password = ""
                                viewModel.unlockWithMasterPassword(chars)
                            },
                            enabled = password.isNotEmpty() && !isBusy,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("unlock_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(stringResource(R.string.unlock_button))
                        }
                    } else {
                        Button(
                            onClick = {
                                val chars = password.toCharArray()
                                password = ""
                                viewModel.unlockWithMasterPassword(chars)
                            },
                            enabled = password.isNotEmpty() && !isBusy,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("unlock_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Unlock Vault")
                        }

                        if (availability == BiometricPromptHelper.Availability.NONE_ENROLLED) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = {
                                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                                    } else {
                                        Intent(Settings.ACTION_SECURITY_SETTINGS)
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            ) {
                                Text("Add device biometrics in Settings")
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.feature.onboarding

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.biometric.BiometricPromptHelper
import com.example.core.crypto.PasswordGenerator
import com.example.feature.vault.VaultViewModel
import com.example.ui.theme.MonospacePasswordStyle
import com.example.ui.theme.MonospaceTerminalLabelStyle

@Composable
fun OnboardingScreen(
    viewModel: VaultViewModel,
    isBusy: Boolean,
    errorMessage: String?,
    onFinished: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var masterPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var biometricEnrolled by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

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

    BackHandler(enabled = step == 1) {
        step = 0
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
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "STEP ${step + 1} OF 4",
                        style = MonospaceTerminalLabelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    EmberProgressBar(progress = (step + 1) / 4f)
                }

                when (step) {
                    0 -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "Private Offline Vault",
                                    style = MaterialTheme.typography.headlineMedium
                                )
                                Text(
                                    text = "Passwords, API keys, 2FA codes, and passkeys stored encrypted only on your device.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                                EmberFeatureRow(
                                    icon = Icons.Rounded.Fingerprint,
                                    title = "Biometric First",
                                    subtitle = "Unlock and reveal credentials with a single touch"
                                )
                                EmberFeatureRow(
                                    icon = Icons.Rounded.Shield,
                                    title = "Zero Network Access",
                                    subtitle = "No cloud sync, accounts, or telemetry"
                                )
                                EmberFeatureRow(
                                    icon = Icons.Rounded.PhonelinkSetup,
                                    title = "Autofill & Passkeys",
                                    subtitle = "Fill credentials directly in apps and browsers"
                                )
                            }
                        }

                        Button(
                            onClick = { step = 1 },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_get_started_button")
                        ) {
                            Text("Get Started")
                        }
                    }

                    1 -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Text(
                                    text = "Create Master Password",
                                    style = MaterialTheme.typography.headlineSmall
                                )
                                Text(
                                    text = "Protects your vault alongside biometrics and lets you recover backups.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                val entropy = remember(masterPassword) {
                                    val chars = masterPassword.toCharArray()
                                    val bits = PasswordGenerator.estimateEntropyBits(chars)
                                    chars.fill('\u0000')
                                    bits
                                }
                                val strength = PasswordGenerator.rateStrength(entropy)

                                OutlinedTextField(
                                    value = masterPassword,
                                    onValueChange = {
                                        masterPassword = it
                                        localError = null
                                        viewModel.clearAuthError()
                                    },
                                    label = { Text("Master password (8+ characters)") },
                                    singleLine = true,
                                    textStyle = MonospacePasswordStyle,
                                    shape = RoundedCornerShape(8.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                        focusedContainerColor = MaterialTheme.colorScheme.background,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.background
                                    ),
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Next
                                    ),
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { showPassword = !showPassword },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showPassword) "Hide password" else "Show password"
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("onboarding_master_password_input")
                                )

                                if (masterPassword.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        EmberProgressBar(
                                            progress = (entropy / 100.0).toFloat().coerceIn(0.08f, 1f)
                                        )
                                        Text(
                                            text = "Strength: ${strength.label} (${entropy.toInt()} bits)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = confirmPassword,
                                    onValueChange = {
                                        confirmPassword = it
                                        localError = null
                                    },
                                    label = { Text("Confirm master password") },
                                    singleLine = true,
                                    textStyle = MonospacePasswordStyle,
                                    shape = RoundedCornerShape(8.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                        focusedContainerColor = MaterialTheme.colorScheme.background,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.background
                                    ),
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("onboarding_confirm_password_input")
                                )

                                val activeError = localError ?: errorMessage
                                if (!activeError.isNullOrBlank()) {
                                    Text(
                                        text = activeError,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                when {
                                    masterPassword.length < 8 -> {
                                        localError = "Use at least 8 characters"
                                    }
                                    masterPassword != confirmPassword -> {
                                        localError = "Passwords do not match"
                                    }
                                    else -> {
                                        val chars = masterPassword.toCharArray()
                                        masterPassword = ""
                                        confirmPassword = ""
                                        viewModel.createVault(chars) {
                                            step = 2
                                        }
                                    }
                                }
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_create_vault_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Create Vault")
                        }
                    }

                    2 -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fingerprint,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "Biometric Unlock",
                                    style = MaterialTheme.typography.headlineSmall
                                )
                                Text(
                                    text = "Make fingerprint or face verification your primary way to unlock Keystone and fill logins.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (biometricEnrolled) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = "Biometric unlock active",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                } else if (availability == BiometricPromptHelper.Availability.NONE_ENROLLED) {
                                    Text(
                                        text = "No biometrics are enrolled on this device yet.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else if (availability == BiometricPromptHelper.Availability.UNAVAILABLE) {
                                    Text(
                                        text = "Biometric hardware is unavailable on this device.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (!localError.isNullOrBlank()) {
                                    Text(
                                        text = localError.orEmpty(),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        if (!biometricEnrolled && availability == BiometricPromptHelper.Availability.AVAILABLE) {
                            Button(
                                onClick = {
                                    val activity = context as? FragmentActivity ?: return@Button
                                    viewModel.prepareBiometricEncryptCipher().onSuccess { cipher ->
                                        viewModel.beginExternalFlow()
                                        BiometricPromptHelper.authenticateWithCipher(
                                            activity = activity,
                                            cipher = cipher,
                                            title = "Enable Biometric Unlock",
                                            subtitle = "Verify biometrics to make it your primary unlock",
                                            negativeButtonText = "Cancel",
                                            onSuccess = { authedCipher ->
                                                viewModel.endExternalFlow()
                                                viewModel.enrollBiometrics(authedCipher)
                                                biometricEnrolled = true
                                                localError = null
                                            },
                                            onError = {
                                                viewModel.endExternalFlow()
                                                localError = it
                                            }
                                        )
                                    }.onFailure {
                                        localError = it.message
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("onboarding_enroll_biometric_button")
                            ) {
                                Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Enable Biometric Unlock")
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = { step = 3 },
                                    modifier = Modifier.testTag("onboarding_to_system_wizard_button")
                                ) {
                                    Text("Set up later")
                                }
                            }
                        } else if (!biometricEnrolled && availability == BiometricPromptHelper.Availability.NONE_ENROLLED) {
                            Button(
                                onClick = {
                                    viewModel.beginExternalFlow()
                                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                                    } else {
                                        Intent(Settings.ACTION_SECURITY_SETTINGS)
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text("Set Up Device Biometrics")
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = { step = 3 },
                                    modifier = Modifier.testTag("onboarding_to_system_wizard_button")
                                ) {
                                    Text("Continue without biometrics")
                                }
                            }
                        } else {
                            Button(
                                onClick = { step = 3 },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("onboarding_to_system_wizard_button")
                            ) {
                                Text("Continue")
                            }
                        }
                    }

                    3 -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "System Autofill",
                                    style = MaterialTheme.typography.headlineSmall
                                )
                                Text(
                                    text = "Turn on Keystone for autofill across your apps and browsers.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                OutlinedButton(
                                    onClick = {
                                        viewModel.beginExternalFlow()
                                        val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                        runCatching { context.startActivity(intent) }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("onboarding_set_autofill_button")
                                ) {
                                    Icon(Icons.Rounded.PhonelinkSetup, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Set Default Autofill Service")
                                }

                                OutlinedButton(
                                    onClick = {
                                        viewModel.beginExternalFlow()
                                        val chromeIntent = Intent(Intent.ACTION_APPLICATION_PREFERENCES).apply {
                                            addCategory(Intent.CATEGORY_DEFAULT)
                                            addCategory(Intent.CATEGORY_APP_BROWSER)
                                            addCategory(Intent.CATEGORY_PREFERENCE)
                                        }
                                        val chooser = Intent.createChooser(chromeIntent, "Browser Autofill Settings")
                                        runCatching { context.startActivity(chooser) }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("onboarding_chrome_autofill_button")
                                ) {
                                    Icon(Icons.Rounded.Language, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Chrome Autofill Settings")
                                }

                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.beginExternalFlow()
                                            runCatching {
                                                val cm = CredentialManager.create(context)
                                                cm.createSettingsPendingIntent().send()
                                            }.onFailure {
                                                val intent = Intent(Settings.ACTION_CREDENTIAL_PROVIDER).apply {
                                                    data = Uri.parse("package:${context.packageName}")
                                                }
                                                runCatching { context.startActivity(intent) }
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("onboarding_passkey_settings_button")
                                    ) {
                                        Icon(Icons.Rounded.Key, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Enable Passkey Provider")
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = onFinished,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_finish_button")
                        ) {
                            Text("Open Vault")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmberProgressBar(progress: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

@Composable
private fun EmberFeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(20.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

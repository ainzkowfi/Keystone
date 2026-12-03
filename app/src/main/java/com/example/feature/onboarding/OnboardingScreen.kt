package com.example.feature.onboarding

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import com.example.core.biometric.BiometricPromptHelper
import com.example.core.crypto.PasswordGenerator
import com.example.feature.vault.VaultViewModel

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

    BackHandler(enabled = step in 1..1) {
        step = 0
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LinearProgressIndicator(
                    progress = { (step + 1) / 4f },
                    modifier = Modifier.fillMaxWidth()
                )

                when (step) {
                    0 -> {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Offline Password Vault",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Your passwords, 2FA codes, and passkeys stay encrypted strictly on this device.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        ListItem(
                            headlineContent = { Text("100% Offline") },
                            supportingContent = { Text("No network access, tracking, or cloud sync") },
                            leadingContent = {
                                Icon(Icons.Rounded.Shield, contentDescription = null)
                            }
                        )
                        ListItem(
                            headlineContent = { Text("Hardware-Backed Security") },
                            supportingContent = { Text("Protected by your master password and biometrics") },
                            leadingContent = {
                                Icon(Icons.Rounded.Key, contentDescription = null)
                            }
                        )
                        ListItem(
                            headlineContent = { Text("System Autofill & Passkeys") },
                            supportingContent = { Text("Autofill directly across apps and Chrome") },
                            leadingContent = {
                                Icon(Icons.Rounded.PhonelinkSetup, contentDescription = null)
                            }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { step = 1 },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_get_started_button")
                        ) {
                            Text("Continue")
                        }
                    }

                    1 -> {
                        Text(
                            text = "Create Master Password",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Keystone has no cloud account or password reset. If you lose your master password and have no local backup, your vault cannot be recovered.",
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
                            label = { Text("Master password (10+ characters)") },
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
                            ),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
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
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { (entropy / 100.0).toFloat().coerceIn(0.05f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "Estimated entropy: ${entropy.toInt()} bits (${strength.label})",
                                    style = MaterialTheme.typography.labelMedium,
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

                        Button(
                            onClick = {
                                when {
                                    masterPassword.length < 8 -> {
                                        localError = "Use at least 8 characters for your master password"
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_create_vault_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.height(18.dp).width(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Create Encrypted Vault")
                        }
                    }

                    2 -> {
                        val availability = remember {
                            BiometricPromptHelper.checkAvailability(context)
                        }
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Biometric Unlock",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Use your fingerprint or face to unlock your vault quickly.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (biometricEnrolled) {
                            ListItem(
                                headlineContent = { Text("Biometrics enabled") },
                                leadingContent = {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            )
                        } else if (availability == BiometricPromptHelper.Availability.AVAILABLE) {
                            Button(
                                onClick = {
                                    val activity = context as? FragmentActivity ?: return@Button
                                    viewModel.prepareBiometricEncryptCipher().onSuccess { cipher ->
                                        BiometricPromptHelper.authenticateWithCipher(
                                            activity = activity,
                                            cipher = cipher,
                                            title = "Enable Biometric Unlock",
                                            subtitle = "Verify biometrics to unlock Keystone quickly",
                                            negativeButtonText = "Cancel",
                                            onSuccess = { authedCipher ->
                                                viewModel.enrollBiometrics(authedCipher)
                                                biometricEnrolled = true
                                            },
                                            onError = { localError = it }
                                        )
                                    }.onFailure {
                                        localError = it.message
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_enroll_biometric_button")
                            ) {
                                Text("Enable Biometrics")
                            }
                        } else {
                            Text(
                                text = "Strong biometrics are not enrolled on this device. You can enable them later in Settings.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        if (!localError.isNullOrBlank()) {
                            Text(
                                text = localError.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = { step = 3 },
                                modifier = Modifier.testTag("onboarding_to_system_wizard_button")
                            ) {
                                Text(if (biometricEnrolled) "Next" else "Skip for now")
                            }
                        }
                    }

                    3 -> {
                        Text(
                            text = "Replace System Password Manager",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Configure Android and Chrome to route autofill and passkeys to Keystone offline.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_set_autofill_button")
                        ) {
                            Icon(Icons.Rounded.PhonelinkSetup, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Set Default Autofill Service")
                        }

                        OutlinedButton(
                            onClick = {
                                val chromeIntent = Intent(Intent.ACTION_APPLICATION_PREFERENCES).apply {
                                    addCategory(Intent.CATEGORY_DEFAULT)
                                    addCategory(Intent.CATEGORY_APP_BROWSER)
                                    addCategory(Intent.CATEGORY_PREFERENCE)
                                }
                                val chooser = Intent.createChooser(chromeIntent, "Open Browser Autofill Settings")
                                runCatching { context.startActivity(chooser) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_chrome_autofill_button")
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Chrome Autofill Settings")
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            OutlinedButton(
                                onClick = {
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_passkey_settings_button")
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Enable Passkey Provider (Android 14+)")
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Button(
                            onClick = onFinished,
                            modifier = Modifier
                                .fillMaxWidth()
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

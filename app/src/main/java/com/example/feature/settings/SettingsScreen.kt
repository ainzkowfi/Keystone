package com.example.feature.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.biometric.BiometricPromptHelper
import com.example.core.crypto.KdfBenchmarkResult
import com.example.core.crypto.ScreenSecurityHelper
import com.example.core.crypto.VaultSlotMetadata
import com.example.core.vault.DomainAliasEntity
import com.example.feature.vault.AutoLockTimerChip
import com.example.feature.vault.TerminalHaptics
import com.example.feature.vault.VaultViewModel
import com.example.feature.vault.rememberActionGateState
import com.example.ui.theme.MonospacePasswordStyle
import com.example.ui.theme.MonospaceTerminalLabelStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: VaultViewModel,
    metadata: VaultSlotMetadata?,
    aliases: List<DomainAliasEntity>,
    benchmarkResult: KdfBenchmarkResult?,
    autoLockRemainingSeconds: Int?,
    onResetTimer: () -> Unit,
    triggerImportOnOpen: Boolean = false,
    onImportTriggerConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun checkAutofillDefault(): Boolean {
        val afm = context.getSystemService(AutofillManager::class.java)
        return afm?.hasEnabledAutofillServices() == true
    }

    fun checkNotificationLabel(): String {
        return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            "On"
        } else {
            "Tap to turn on"
        }
    }

    var isDefaultAutofill by remember { mutableStateOf(checkAutofillDefault()) }
    var biometricAvailability by remember {
        mutableStateOf(BiometricPromptHelper.checkAvailability(context))
    }
    var notificationStatusText by remember { mutableStateOf(checkNotificationLabel()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isDefaultAutofill = checkAutofillDefault()
                biometricAvailability = BiometricPromptHelper.checkAvailability(context)
                notificationStatusText = checkNotificationLabel()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showChromeGuideDialog by remember { mutableStateOf(false) }
    var showAliasesDialog by remember { mutableStateOf(false) }

    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        viewModel.endExternalFlow()
        if (uri != null) {
            pendingExportUri = uri
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.endExternalFlow()
        if (uri != null) {
            pendingImportUri = uri
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.endExternalFlow()
        notificationStatusText = if (granted) "On" else "Off"
    }

    val actionGate = rememberActionGateState(
        requireVerification = metadata?.requireBiometricForActions ?: true,
        onVerifyMasterPassword = viewModel::verifyMasterPasswordForAction,
        onResetTimer = onResetTimer
    )

    LaunchedEffect(triggerImportOnOpen) {
        if (triggerImportOnOpen) {
            onImportTriggerConsumed()
            viewModel.beginExternalFlow()
            importLauncher.launch(arrayOf("*/*"))
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineSmall
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                actions = {
                    AutoLockTimerChip(
                        remainingSeconds = autoLockRemainingSeconds,
                        onResetClick = onResetTimer,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                SettingsCardSection(title = "SECURITY") {
                    val biometricStatus = when {
                        metadata?.biometricInvalidated == true ->
                            "Biometrics changed — unlock with password to re-enable"
                        biometricAvailability == BiometricPromptHelper.Availability.NONE_ENROLLED ->
                            "No biometrics set on this device — tap to add"
                        biometricAvailability != BiometricPromptHelper.Availability.AVAILABLE ->
                            "Unavailable on this device"
                        metadata?.biometricEnabled == true -> "Primary unlock active"
                        else -> "Tap switch to make biometrics primary"
                    }

                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Biometric Unlock") },
                        supportingContent = { Text(biometricStatus) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = metadata?.biometricEnabled == true,
                                enabled = biometricAvailability == BiometricPromptHelper.Availability.AVAILABLE,
                                onCheckedChange = { enable ->
                                    TerminalHaptics.toggle(view, enable)
                                    if (!enable) {
                                        viewModel.disableBiometrics()
                                    } else {
                                        val activity = context as? FragmentActivity ?: return@Switch
                                        viewModel.prepareBiometricEncryptCipher().onSuccess { cipher ->
                                            viewModel.beginExternalFlow()
                                            BiometricPromptHelper.authenticateWithCipher(
                                                activity = activity,
                                                cipher = cipher,
                                                title = "Enable Biometric Unlock",
                                                subtitle = "Verify biometrics to unlock Keystone quickly",
                                                negativeButtonText = "Cancel",
                                                onSuccess = { authedCipher ->
                                                    viewModel.endExternalFlow()
                                                    TerminalHaptics.confirm(view)
                                                    viewModel.enrollBiometrics(authedCipher)
                                                },
                                                onError = {
                                                    viewModel.endExternalFlow()
                                                }
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("settings_biometric_switch")
                            )
                        },
                        modifier = if (biometricAvailability == BiometricPromptHelper.Availability.NONE_ENROLLED) {
                            Modifier.clickable {
                                viewModel.beginExternalFlow()
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                                } else {
                                    Intent(Settings.ACTION_SECURITY_SETTINGS)
                                }
                                runCatching { context.startActivity(intent) }
                            }
                        } else {
                            Modifier
                        }
                    )
                    SettingsCardDivider()

                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Verify Before Sensitive Actions") },
                        supportingContent = {
                            Text("Require biometrics before viewing, copying, or exporting")
                        },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = metadata?.requireBiometricForActions ?: true,
                                onCheckedChange = {
                                    TerminalHaptics.toggle(view, it)
                                    viewModel.setRequireBiometricForActions(it)
                                },
                                modifier = Modifier.testTag("settings_biometric_actions_switch")
                            )
                        }
                    )
                    SettingsCardDivider()

                    val timeoutLabel = when (metadata?.autoLockTimeoutSeconds ?: 60) {
                        0 -> "Immediately on exit"
                        30 -> "After 30 seconds"
                        60 -> "After 1 minute"
                        else -> "After 5 minutes"
                    }
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Auto-Lock") },
                        supportingContent = { Text(timeoutLabel) },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier
                            .clickable { showAutoLockDialog = true }
                            .testTag("settings_autolock_row")
                    )
                    SettingsCardDivider()

                    val screenProtected = ScreenSecurityHelper.shouldEnableFlagSecure(
                        metadata?.screenSecurityOverride
                    )
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Block Screenshots") },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = screenProtected,
                                onCheckedChange = {
                                    TerminalHaptics.toggle(view, it)
                                    viewModel.setScreenSecurityEnabled(it)
                                },
                                modifier = Modifier.testTag("settings_flag_secure_switch")
                            )
                        }
                    )
                    SettingsCardDivider()

                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Change Master Password") },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Password,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier
                            .clickable {
                                actionGate.runProtectedAction(
                                    actionTitle = "Verify to Change Password",
                                    actionSubtitle = "Confirm identity before changing master password"
                                ) {
                                    showChangePasswordDialog = true
                                }
                            }
                            .testTag("settings_change_password_row")
                    )
                    SettingsCardDivider()

                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Unlock Speed Calibration") },
                        supportingContent = benchmarkResult?.let { res ->
                            { Text("${res.elapsedMs} ms") }
                        },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier
                            .clickable { viewModel.runArgon2Benchmark() }
                            .testTag("settings_benchmark_row")
                    )
                }
            }

            item {
                SettingsCardSection(title = "AUTOFILL & PASSKEYS") {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Default Autofill") },
                        supportingContent = {
                            Text(if (isDefaultAutofill) "Active" else "Tap to turn on")
                        },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.PhonelinkSetup,
                                contentDescription = null,
                                tint = if (isDefaultAutofill) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        },
                        modifier = Modifier
                            .clickable {
                                viewModel.beginExternalFlow()
                                val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                runCatching { context.startActivity(intent) }
                            }
                            .testTag("settings_autofill_row")
                    )
                    SettingsCardDivider()

                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Chrome Autofill") },
                        supportingContent = { Text("Set Chrome to use another autofill service") },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier
                            .clickable { showChromeGuideDialog = true }
                            .testTag("settings_chrome_row")
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        SettingsCardDivider()
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text("Passkey Provider") },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            modifier = Modifier.clickable {
                                viewModel.beginExternalFlow()
                                runCatching {
                                    CredentialManager.create(context).createSettingsPendingIntent().send()
                                }.onFailure {
                                    val intent = Intent(Settings.ACTION_CREDENTIAL_PROVIDER).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    runCatching { context.startActivity(intent) }
                                }
                            }
                        )
                    }

                    SettingsCardDivider()
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Linked Apps & Websites") },
                        supportingContent = if (aliases.isNotEmpty()) {
                            { Text("${aliases.size} linked") }
                        } else null,
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier.clickable { showAliasesDialog = true }
                    )
                }
            }

            item {
                val lastBackupText = remember(metadata?.lastBackupTimestamp) {
                    val ts = metadata?.lastBackupTimestamp ?: 0L
                    if (ts == 0L) null
                    else "Last: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))}"
                }

                SettingsCardSection(title = "BACKUP & VAULT") {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Export Backup") },
                        supportingContent = lastBackupText?.let { txt -> { Text(txt) } },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Backup,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        modifier = Modifier
                            .clickable {
                                actionGate.runProtectedAction(
                                    actionTitle = "Verify to Export Backup",
                                    actionSubtitle = "Confirm identity before exporting your backup"
                                ) {
                                    val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                                    viewModel.beginExternalFlow()
                                    exportLauncher.launch("keystone-backup-$stamp.kstone")
                                }
                            }
                            .testTag("settings_export_backup_row")
                    )
                    SettingsCardDivider()

                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Restore Backup") },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Restore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier
                            .clickable {
                                viewModel.beginExternalFlow()
                                importLauncher.launch(arrayOf("*/*"))
                            }
                            .testTag("settings_import_backup_row")
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        SettingsCardDivider()
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text("Backup Reminders") },
                            supportingContent = { Text(notificationStatusText) },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Notifications,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            modifier = Modifier.clickable {
                                viewModel.beginExternalFlow()
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        )
                    }

                    SettingsCardDivider()
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(
                                text = "Lock Vault",
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        modifier = Modifier
                            .clickable { viewModel.lockVault() }
                            .testTag("settings_lock_vault_row")
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showAutoLockDialog) {
        val current = metadata?.autoLockTimeoutSeconds ?: 60
        val options = listOf(
            0 to "Immediately on exit",
            30 to "30 seconds",
            60 to "1 minute",
            300 to "5 minutes"
        )
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Auto-Lock Timeout", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    options.forEach { (sec, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setAutoLockTimeout(sec)
                                    showAutoLockDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = current == sec,
                                onClick = {
                                    viewModel.setAutoLockTimeout(sec)
                                    showAutoLockDialog = false
                                }
                            )
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutoLockDialog = false }) { Text("Close") }
            }
        )
    }

    if (showChangePasswordDialog) {
        var currentPwd by remember { mutableStateOf("") }
        var newPwd by remember { mutableStateOf("") }
        var confirmPwd by remember { mutableStateOf("") }
        var dialogError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Change Master Password", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = currentPwd,
                        onValueChange = { currentPwd = it; dialogError = null },
                        label = { Text("Current master password") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        textStyle = MonospacePasswordStyle,
                        colors = emberFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPwd,
                        onValueChange = { newPwd = it; dialogError = null },
                        label = { Text("New master password (8+ chars)") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        textStyle = MonospacePasswordStyle,
                        colors = emberFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPwd,
                        onValueChange = { confirmPwd = it; dialogError = null },
                        label = { Text("Confirm new password") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        textStyle = MonospacePasswordStyle,
                        colors = emberFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!dialogError.isNullOrBlank()) {
                        Text(
                            text = dialogError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        when {
                            newPwd.length < 8 -> dialogError = "Use at least 8 characters"
                            newPwd != confirmPwd -> dialogError = "New passwords do not match"
                            else -> {
                                val curChars = currentPwd.toCharArray()
                                val newChars = newPwd.toCharArray()
                                viewModel.changeMasterPassword(curChars, newChars) { ok, msg ->
                                    if (ok) {
                                        currentPwd = ""
                                        newPwd = ""
                                        confirmPwd = ""
                                        showChangePasswordDialog = false
                                    } else {
                                        dialogError = msg
                                    }
                                }
                            }
                        }
                    }
                ) {
                    Text("Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showChromeGuideDialog) {
        AlertDialog(
            onDismissRequest = { showChromeGuideDialog = false },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Enable Autofill in Chrome", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "In Chrome, open Settings > Autofill services, choose \"Autofill using another service\", and restart Chrome.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        showChromeGuideDialog = false
                        viewModel.beginExternalFlow()
                        val intent = Intent(Intent.ACTION_APPLICATION_PREFERENCES).apply {
                            addCategory(Intent.CATEGORY_DEFAULT)
                            addCategory(Intent.CATEGORY_APP_BROWSER)
                            addCategory(Intent.CATEGORY_PREFERENCE)
                        }
                        val chooser = Intent.createChooser(intent, "Pick Browser")
                        runCatching { context.startActivity(chooser) }
                    }
                ) {
                    Text("Open Browser Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showChromeGuideDialog = false }) { Text("Close") }
            }
        )
    }

    if (showAliasesDialog) {
        AlertDialog(
            onDismissRequest = { showAliasesDialog = false },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Linked Apps & Websites", style = MaterialTheme.typography.titleLarge) },
            text = {
                if (aliases.isEmpty()) {
                    Text(
                        "No linked apps yet. Autofill any app or open an app entry to link its website.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        aliases.forEach { alias ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(alias.packageName, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "-> ${alias.webDomain}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.deleteAlias(alias.id) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove alias")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAliasesDialog = false }) { Text("Done") }
            }
        )
    }

    val exportUri = pendingExportUri
    if (exportUri != null) {
        var backupPwd by remember(exportUri) { mutableStateOf("") }
        var confirmBackupPwd by remember(exportUri) { mutableStateOf("") }
        var err by remember(exportUri) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { pendingExportUri = null },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Protect Backup File", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Choose a passphrase to encrypt this backup file.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = backupPwd,
                        onValueChange = { backupPwd = it; err = null },
                        label = { Text("Backup passphrase") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        textStyle = MonospacePasswordStyle,
                        colors = emberFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmBackupPwd,
                        onValueChange = { confirmBackupPwd = it; err = null },
                        label = { Text("Confirm passphrase") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        textStyle = MonospacePasswordStyle,
                        colors = emberFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!err.isNullOrBlank()) {
                        Text(
                            text = err.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        when {
                            backupPwd.length < 6 -> err = "Use at least 6 characters"
                            backupPwd != confirmBackupPwd -> err = "Passphrases do not match"
                            else -> {
                                val chars = backupPwd.toCharArray()
                                backupPwd = ""
                                confirmBackupPwd = ""
                                pendingExportUri = null
                                viewModel.exportEncryptedBackup(exportUri, chars)
                            }
                        }
                    }
                ) { Text("Export") }
            },
            dismissButton = {
                TextButton(onClick = { pendingExportUri = null }) { Text("Cancel") }
            }
        )
    }

    val importUri = pendingImportUri
    if (importUri != null) {
        var backupPwd by remember(importUri) { mutableStateOf("") }
        var replaceExisting by remember(importUri) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Decrypt & Import Backup", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = backupPwd,
                        onValueChange = { backupPwd = it },
                        label = { Text("Backup passphrase") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        textStyle = MonospacePasswordStyle,
                        colors = emberFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = replaceExisting,
                            onCheckedChange = { replaceExisting = it }
                        )
                        Text(
                            text = "Replace existing vault entries",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(8.dp),
                    enabled = backupPwd.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    onClick = {
                        val chars = backupPwd.toCharArray()
                        backupPwd = ""
                        pendingImportUri = null
                        viewModel.importEncryptedBackup(importUri, chars, replaceExisting)
                    }
                ) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsCardSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MonospaceTerminalLabelStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingsCardDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun emberFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedContainerColor = MaterialTheme.colorScheme.background,
    unfocusedContainerColor = MaterialTheme.colorScheme.background
)

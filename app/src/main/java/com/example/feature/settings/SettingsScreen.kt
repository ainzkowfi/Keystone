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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

    var isDefaultAutofill by remember { mutableStateOf(checkAutofillDefault()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isDefaultAutofill = checkAutofillDefault()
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
    var notificationStatusText by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                "Weekly reminders on"
            } else {
                "Tap to enable"
            }
        )
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) pendingExportUri = uri
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationStatusText = if (granted) {
            "Weekly reminders on"
        } else {
            "Permission denied"
        }
    }

    val actionGate = rememberActionGateState(
        requireVerification = metadata?.requireBiometricForActions ?: true,
        onVerifyMasterPassword = viewModel::verifyMasterPasswordForAction,
        onResetTimer = onResetTimer
    )

    if (triggerImportOnOpen) {
        onImportTriggerConsumed()
        importLauncher.launch(arrayOf("*/*"))
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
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
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                SectionHeader("SYSTEM")
                ListItem(
                    headlineContent = { Text("Default Autofill") },
                    supportingContent = {
                        Text(if (isDefaultAutofill) "Active" else "Tap to turn on")
                    },
                    leadingContent = {
                        Icon(Icons.Rounded.PhonelinkSetup, contentDescription = null)
                    },
                    modifier = Modifier
                        .clickable {
                            val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(intent) }
                        }
                        .testTag("settings_autofill_row")
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                ListItem(
                    headlineContent = { Text("Chrome Autofill") },
                    leadingContent = {
                        Icon(Icons.Rounded.Language, contentDescription = null)
                    },
                    modifier = Modifier
                        .clickable { showChromeGuideDialog = true }
                        .testTag("settings_chrome_row")
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ListItem(
                        headlineContent = { Text("Passkey Provider") },
                        leadingContent = {
                            Icon(Icons.Rounded.Key, contentDescription = null)
                        },
                        modifier = Modifier.clickable {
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
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            item {
                SectionHeader("SECURITY")
                val biometricAvailability = remember {
                    BiometricPromptHelper.checkAvailability(context)
                }
                val biometricStatus = when {
                    metadata?.biometricInvalidated == true ->
                        "Biometrics changed — unlock with password to re-enable"
                    biometricAvailability != BiometricPromptHelper.Availability.AVAILABLE ->
                        "Unavailable on this device"
                    else -> null
                }
                ListItem(
                    headlineContent = { Text("Biometric Unlock") },
                    supportingContent = biometricStatus?.let { msg -> { Text(msg) } },
                    leadingContent = {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null)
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
                                        BiometricPromptHelper.authenticateWithCipher(
                                            activity = activity,
                                            cipher = cipher,
                                            title = "Enable Biometric Unlock",
                                            subtitle = "Verify biometrics to unlock Keystone quickly",
                                            negativeButtonText = "Cancel",
                                            onSuccess = { authedCipher ->
                                                TerminalHaptics.confirm(view)
                                                viewModel.enrollBiometrics(authedCipher)
                                            },
                                            onError = { }
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.testTag("settings_biometric_switch")
                        )
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                ListItem(
                    headlineContent = { Text("Verify Before Sensitive Actions") },
                    leadingContent = {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null)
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
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                val timeoutLabel = when (metadata?.autoLockTimeoutSeconds ?: 60) {
                    0 -> "Immediately on exit"
                    30 -> "After 30 seconds"
                    60 -> "After 1 minute"
                    else -> "After 5 minutes"
                }
                ListItem(
                    headlineContent = { Text("Auto-Lock") },
                    supportingContent = { Text(timeoutLabel) },
                    leadingContent = {
                        Icon(Icons.Rounded.Timer, contentDescription = null)
                    },
                    modifier = Modifier
                        .clickable { showAutoLockDialog = true }
                        .testTag("settings_autolock_row")
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                val screenProtected = ScreenSecurityHelper.shouldEnableFlagSecure(
                    metadata?.screenSecurityOverride
                )
                ListItem(
                    headlineContent = { Text("Block Screenshots") },
                    leadingContent = {
                        Icon(Icons.Rounded.Shield, contentDescription = null)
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
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                ListItem(
                    headlineContent = { Text("Change Master Password") },
                    leadingContent = {
                        Icon(Icons.Rounded.Password, contentDescription = null)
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
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                ListItem(
                    headlineContent = { Text("Unlock Speed Calibration") },
                    supportingContent = benchmarkResult?.let { res ->
                        { Text("${res.elapsedMs} ms") }
                    },
                    leadingContent = {
                        Icon(Icons.Rounded.Speed, contentDescription = null)
                    },
                    modifier = Modifier
                        .clickable { viewModel.runArgon2Benchmark() }
                        .testTag("settings_benchmark_row")
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }

            item {
                SectionHeader("BACKUP")
                val lastBackupText = remember(metadata?.lastBackupTimestamp) {
                    val ts = metadata?.lastBackupTimestamp ?: 0L
                    if (ts == 0L) null
                    else "Last: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))}"
                }

                ListItem(
                    headlineContent = { Text("Export Backup") },
                    supportingContent = lastBackupText?.let { txt -> { Text(txt) } },
                    leadingContent = {
                        Icon(Icons.Rounded.Backup, contentDescription = null)
                    },
                    modifier = Modifier
                        .clickable {
                            actionGate.runProtectedAction(
                                actionTitle = "Verify to Export Backup",
                                actionSubtitle = "Confirm identity before exporting your backup"
                            ) {
                                val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                                exportLauncher.launch("keystone-backup-$stamp.kstone")
                            }
                        }
                        .testTag("settings_export_backup_row")
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                ListItem(
                    headlineContent = { Text("Restore Backup") },
                    leadingContent = {
                        Icon(Icons.Rounded.Restore, contentDescription = null)
                    },
                    modifier = Modifier
                        .clickable { importLauncher.launch(arrayOf("*/*")) }
                        .testTag("settings_import_backup_row")
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ListItem(
                        headlineContent = { Text("Backup Reminders") },
                        supportingContent = { Text(notificationStatusText) },
                        leadingContent = {
                            Icon(Icons.Rounded.Notifications, contentDescription = null)
                        },
                        modifier = Modifier.clickable {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    )
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }

                ListItem(
                    headlineContent = { Text("Linked Apps & Websites") },
                    supportingContent = if (aliases.isNotEmpty()) {
                        { Text("${aliases.size} linked") }
                    } else null,
                    leadingContent = {
                        Icon(Icons.Rounded.Link, contentDescription = null)
                    },
                    modifier = Modifier.clickable { showAliasesDialog = true }
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

                ListItem(
                    headlineContent = { Text("Lock Vault") },
                    leadingContent = {
                        Icon(Icons.Rounded.Lock, contentDescription = null)
                    },
                    modifier = Modifier
                        .clickable { viewModel.lockVault() }
                        .testTag("settings_lock_vault_row")
                )
            }
        }
    }

    if (showAutoLockDialog) {
        val current = metadata?.autoLockTimeoutSeconds ?: 60
        val options = listOf(
            0 to "Immediate on background",
            30 to "30 seconds",
            60 to "1 minute",
            300 to "5 minutes"
        )
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            title = { Text("Auto-Lock Timeout") },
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
            title = { Text("Change Master Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = currentPwd,
                        onValueChange = { currentPwd = it; dialogError = null },
                        label = { Text("Current master password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPwd,
                        onValueChange = { newPwd = it; dialogError = null },
                        label = { Text("New master password (8+ chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPwd,
                        onValueChange = { confirmPwd = it; dialogError = null },
                        label = { Text("Confirm new password") },
                        singleLine = true,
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
                TextButton(onClick = {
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
                }) {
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
            title = { Text("Enable Autofill in Chrome") },
            text = {
                Text("In Chrome, open Settings > Autofill services, choose \"Autofill using another service\", and restart Chrome.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showChromeGuideDialog = false
                    val intent = Intent(Intent.ACTION_APPLICATION_PREFERENCES).apply {
                        addCategory(Intent.CATEGORY_DEFAULT)
                        addCategory(Intent.CATEGORY_APP_BROWSER)
                        addCategory(Intent.CATEGORY_PREFERENCE)
                    }
                    val chooser = Intent.createChooser(intent, "Pick Browser")
                    runCatching { context.startActivity(chooser) }
                }) {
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
            title = { Text("Linked Apps & Websites") },
            text = {
                if (aliases.isEmpty()) {
                    Text("No linked apps yet. Open any entry with an app package to link its website.")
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
                                IconButton(onClick = { viewModel.deleteAlias(alias.id) }) {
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
        var backupPwd by remember { mutableStateOf("") }
        var confirmBackupPwd by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { pendingExportUri = null },
            title = { Text("Protect Backup File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Choose a passphrase to encrypt this backup file.")
                    OutlinedTextField(
                        value = backupPwd,
                        onValueChange = { backupPwd = it; err = null },
                        label = { Text("Backup passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmBackupPwd,
                        onValueChange = { confirmBackupPwd = it; err = null },
                        label = { Text("Confirm passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!err.isNullOrBlank()) {
                        Text(err.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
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
                }) { Text("Export") }
            },
            dismissButton = {
                TextButton(onClick = { pendingExportUri = null }) { Text("Cancel") }
            }
        )
    }

    val importUri = pendingImportUri
    if (importUri != null) {
        var backupPwd by remember { mutableStateOf("") }
        var replaceExisting by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("Decrypt & Import Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = backupPwd,
                        onValueChange = { backupPwd = it },
                        label = { Text("Backup passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = replaceExisting,
                            onCheckedChange = { replaceExisting = it }
                        )
                        Text("Replace existing vault entries")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = backupPwd.isNotEmpty(),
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
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MonospaceTerminalLabelStyle,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

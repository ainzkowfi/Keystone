package com.example.feature.vault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.crypto.PasswordOptions
import com.example.core.crypto.TotpEngine
import com.example.core.vault.VaultEntryEntity
import com.example.core.vault.VaultEntryType
import com.example.core.vault.VaultRepository
import com.example.feature.generator.PasswordGeneratorSheet
import com.example.ui.theme.MonospacePasswordStyle
import com.example.ui.theme.MonospaceTerminalLabelStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AddEditEntryScreen(
    existingEntry: VaultEntryEntity?,
    generatorOptions: PasswordOptions,
    generatedPassword: String,
    autoLockRemainingSeconds: Int?,
    autoLockPaused: Boolean = true,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onResetTimer: () -> Unit,
    onOptionsChange: (PasswordOptions) -> Unit,
    onRegenerate: () -> Unit,
    onSave: (VaultEntryEntity) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)

    val view = LocalView.current
    val reduceMotion = rememberReduceMotion()
    var entryType by remember(existingEntry) {
        mutableStateOf(existingEntry?.entryType() ?: VaultEntryType.LOGIN)
    }
    var title by remember(existingEntry) { mutableStateOf(existingEntry?.title.orEmpty()) }
    var username by remember(existingEntry) { mutableStateOf(existingEntry?.username.orEmpty()) }
    var password by remember(existingEntry) { mutableStateOf(existingEntry?.password.orEmpty()) }
    var secretCategory by remember(existingEntry) {
        mutableStateOf(existingEntry?.secretCategory.orEmpty().ifBlank { "API Key" })
    }
    var secretValue by remember(existingEntry) { mutableStateOf(existingEntry?.secretValue.orEmpty()) }
    var webDomain by remember(existingEntry) { mutableStateOf(existingEntry?.webDomain.orEmpty()) }
    var appPackages by remember(existingEntry) {
        mutableStateOf(existingEntry?.linkedPackages().orEmpty())
    }
    var newPackageInput by remember(existingEntry) { mutableStateOf("") }
    var totpInput by remember(existingEntry) { mutableStateOf(existingEntry?.totpSecret.orEmpty()) }
    var totpDigits by remember(existingEntry) { mutableStateOf(existingEntry?.totpDigits ?: 6) }
    var totpPeriod by remember(existingEntry) { mutableStateOf(existingEntry?.totpPeriod ?: 30) }
    var totpAlgorithm by remember(existingEntry) { mutableStateOf(existingEntry?.totpAlgorithm ?: "SHA1") }
    var notes by remember(existingEntry) { mutableStateOf(existingEntry?.notes.orEmpty()) }
    var favorite by remember(existingEntry) { mutableStateOf(existingEntry?.favorite ?: false) }

    var showPassword by remember { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(existingEntry == null) }
    var showGeneratorSheet by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    fun commitPendingPackage() {
        val added = VaultEntryEntity.parseCommaList(newPackageInput)
        if (added.isNotEmpty()) {
            appPackages = (appPackages + added).distinct()
            newPackageInput = ""
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedContainerColor = MaterialTheme.colorScheme.background,
        unfocusedContainerColor = MaterialTheme.colorScheme.background
    )

    with(sharedTransitionScope) {
        val rootMorphModifier = if (!reduceMotion && existingEntry == null) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "add_entry_fab"),
                animatedVisibilityScope = animatedVisibilityScope,
                resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                boundsTransform = { _, _ ->
                    tween(durationMillis = 280, easing = FastOutSlowInEasing)
                }
            )
        } else {
            Modifier
        }

        Scaffold(
            modifier = rootMorphModifier,
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    title = {
                        Text(
                            text = if (existingEntry == null) "New Entry" else "Edit Entry",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Cancel")
                        }
                    },
                    actions = {
                        AutoLockTimerChip(
                            remainingSeconds = autoLockRemainingSeconds,
                            onResetClick = onResetTimer,
                            isPaused = autoLockPaused,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (existingEntry == null) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EmberTypeChip(
                            selected = entryType == VaultEntryType.LOGIN,
                            label = "Login",
                            onClick = { entryType = VaultEntryType.LOGIN },
                            modifier = Modifier.testTag("type_chip_login")
                        )
                        EmberTypeChip(
                            selected = entryType == VaultEntryType.SECRET,
                            label = "Secret / API Key",
                            onClick = { entryType = VaultEntryType.SECRET },
                            modifier = Modifier.testTag("type_chip_secret")
                        )
                        EmberTypeChip(
                            selected = entryType == VaultEntryType.NOTE,
                            label = "Secure Note",
                            onClick = { entryType = VaultEntryType.NOTE },
                            modifier = Modifier.testTag("type_chip_note")
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = {
                                title = it
                                validationError = null
                            },
                            label = {
                                Text(
                                    when (entryType) {
                                        VaultEntryType.SECRET -> "Name (e.g. Stripe Prod Key, SSH Key)"
                                        VaultEntryType.NOTE -> "Title"
                                        else -> "Title (e.g. GitHub)"
                                    }
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("entry_title_input")
                        )

                        if (entryType == VaultEntryType.SECRET) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("API Key", "Token", "Private Key", "Recovery Key").forEach { preset ->
                                    EmberTypeChip(
                                        selected = secretCategory == preset,
                                        label = preset,
                                        onClick = { secretCategory = preset }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = secretCategory,
                                onValueChange = { secretCategory = it },
                                label = { Text("Key type / environment (optional)") },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = secretValue,
                                onValueChange = {
                                    secretValue = it
                                    validationError = null
                                },
                                label = { Text("Secret string or long key (${secretValue.length} chars)") },
                                textStyle = MonospacePasswordStyle,
                                shape = RoundedCornerShape(8.dp),
                                colors = fieldColors,
                                minLines = 4,
                                maxLines = 10,
                                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    Row {
                                        IconButton(
                                            onClick = { showGeneratorSheet = true },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("open_generator_sheet_button")
                                        ) {
                                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Generate random key")
                                        }
                                        IconButton(
                                            onClick = { showSecret = !showSecret },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showSecret) "Hide secret" else "Show secret"
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("entry_secret_value_input")
                            )
                        } else if (entryType != VaultEntryType.NOTE) {
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                label = { Text("Username or email") },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("entry_username_input")
                            )

                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Password") },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                colors = fieldColors,
                                textStyle = MonospacePasswordStyle,
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    Row {
                                        IconButton(
                                            onClick = { showGeneratorSheet = true },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("open_generator_sheet_button")
                                        ) {
                                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Generate password")
                                        }
                                        IconButton(
                                            onClick = { showPassword = !showPassword },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showPassword) "Hide password" else "Show password"
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("entry_password_input")
                            )

                            OutlinedTextField(
                                value = webDomain,
                                onValueChange = { webDomain = it },
                                label = { Text("Website domain (e.g. github.com)") },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("entry_domain_input")
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (appPackages.isNotEmpty()) {
                                    Text(
                                        text = "LINKED ANDROID APPS (${appPackages.size})",
                                        style = MonospaceTerminalLabelStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    appPackages.forEach { pkg ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.background,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = pkg,
                                                    style = MonospacePasswordStyle,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                IconButton(
                                                    onClick = {
                                                        TerminalHaptics.tick(view)
                                                        appPackages = appPackages.filterNot { it == pkg }
                                                    },
                                                    modifier = Modifier.minimumInteractiveComponentSize()
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = "Remove $pkg",
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = newPackageInput,
                                    onValueChange = { newPackageInput = it },
                                    label = {
                                        Text(
                                            if (appPackages.isEmpty()) {
                                                "Android app package (optional)"
                                            } else {
                                                "Add another Android app package"
                                            }
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(8.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = { commitPendingPackage() }
                                    ),
                                    trailingIcon = {
                                        if (newPackageInput.isNotBlank()) {
                                            IconButton(
                                                onClick = {
                                                    TerminalHaptics.tick(view)
                                                    commitPendingPackage()
                                                },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("add_app_package_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Add,
                                                    contentDescription = "Add Android package"
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("entry_app_package_input")
                                )
                            }

                            OutlinedTextField(
                                value = totpInput,
                                onValueChange = { raw ->
                                    if (raw.startsWith("otpauth://", ignoreCase = true)) {
                                        val parsed = TotpEngine.parseOtpAuthUri(raw)
                                        if (parsed != null) {
                                            totpInput = parsed.secretBase32
                                            totpDigits = parsed.digits
                                            totpPeriod = parsed.periodSeconds
                                            totpAlgorithm = parsed.algorithm
                                            if (title.isBlank() && parsed.issuer.isNotBlank()) {
                                                title = parsed.issuer
                                            }
                                            if (username.isBlank() && parsed.accountName.isNotBlank()) {
                                                username = parsed.accountName
                                            }
                                        } else {
                                            totpInput = raw
                                        }
                                    } else {
                                        totpInput = raw
                                    }
                                    validationError = null
                                },
                                label = { Text("2FA TOTP secret or otpauth:// URI (optional)") },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                colors = fieldColors,
                                textStyle = MonospacePasswordStyle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("entry_totp_input")
                            )
                        }

                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Notes") },
                            shape = RoundedCornerShape(8.dp),
                            colors = fieldColors,
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("entry_notes_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Pin as favorite", style = MaterialTheme.typography.bodyLarge)
                            Switch(
                                checked = favorite,
                                onCheckedChange = {
                                    TerminalHaptics.toggle(view, it)
                                    favorite = it
                                }
                            )
                        }
                    }
                }

                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Button(
                    onClick = {
                        val trimmedTitle = title.trim()
                        val cleanTotp = if (totpInput.isBlank()) "" else TotpEngine.normalizeBase32(totpInput)
                        when {
                            trimmedTitle.isEmpty() -> {
                                TerminalHaptics.reject(view)
                                validationError = "Enter a title for this entry"
                            }
                            entryType == VaultEntryType.SECRET && secretValue.isBlank() -> {
                                TerminalHaptics.reject(view)
                                validationError = "Paste or generate a secret string or API key"
                            }
                            totpInput.isNotBlank() && !TotpEngine.isValidBase32(totpInput) -> {
                                TerminalHaptics.reject(view)
                                validationError = "Invalid Base32 TOTP secret or otpauth:// URI"
                            }
                            else -> {
                                val finalPackages = (appPackages + VaultEntryEntity.parseCommaList(newPackageInput)).distinct()
                                val origPackages = existingEntry?.linkedPackages().orEmpty()
                                val origCerts = existingEntry?.linkedSigningCerts().orEmpty()
                                val preservedCerts = when {
                                    existingEntry == null -> ""
                                    finalPackages == origPackages -> existingEntry.appSigningCertSha256
                                    origCerts.size >= origPackages.size -> VaultEntryEntity.joinCommaList(
                                        finalPackages.mapNotNull { pkg ->
                                            val idx = origPackages.indexOf(pkg)
                                            if (idx >= 0) origCerts.getOrNull(idx) else null
                                        }
                                    )
                                    else -> ""
                                }
                                val now = System.currentTimeMillis()
                                val saved = (existingEntry ?: VaultEntryEntity(
                                    type = entryType.name,
                                    title = trimmedTitle,
                                    createdAt = now
                                )).copy(
                                    title = trimmedTitle,
                                    username = username.trim(),
                                    password = password,
                                    secretValue = secretValue,
                                    secretCategory = if (entryType == VaultEntryType.SECRET) secretCategory.trim() else existingEntry?.secretCategory.orEmpty(),
                                    webDomain = VaultRepository.normalizeDomain(webDomain),
                                    appPackageName = VaultEntryEntity.joinCommaList(finalPackages),
                                    appSigningCertSha256 = preservedCerts,
                                    totpSecret = cleanTotp,
                                    totpDigits = totpDigits,
                                    totpPeriod = totpPeriod,
                                    totpAlgorithm = totpAlgorithm,
                                    notes = notes,
                                    favorite = favorite,
                                    updatedAt = now
                                )
                                TerminalHaptics.confirm(view)
                                onSave(saved)
                            }
                        }
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("save_entry_button")
                ) {
                    Text("Save Entry", style = MaterialTheme.typography.labelLarge)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showGeneratorSheet) {
        PasswordGeneratorSheet(
            options = generatorOptions,
            generatedPassword = generatedPassword,
            onOptionsChange = onOptionsChange,
            onRegenerate = onRegenerate,
            onUsePassword = { chosen ->
                if (entryType == VaultEntryType.SECRET) {
                    secretValue = chosen
                } else {
                    password = chosen
                }
                showGeneratorSheet = false
            },
            onDismiss = { showGeneratorSheet = false }
        )
    }
}

@Composable
private fun EmberTypeChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = CircleShape,
        label = { Text(label) },
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outline,
            selectedBorderColor = MaterialTheme.colorScheme.primary
        ),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surface,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = modifier
    )
}

package com.example.feature.vault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.crypto.TotpEngine
import com.example.core.vault.VaultEntryEntity
import com.example.ui.theme.MonospacePasswordStyle
import com.example.ui.theme.MonospaceTerminalLabelStyle
import com.example.ui.theme.MonospaceTotpStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun EntryDetailScreen(
    entry: VaultEntryEntity?,
    epochSeconds: Long,
    autoLockRemainingSeconds: Int?,
    requireBiometricForActions: Boolean,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onResetTimer: () -> Unit,
    onVerifyMasterPassword: suspend (CharArray) -> Boolean,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
    onCopySensitive: (label: String, secret: String) -> Unit,
    onLinkDomainAlias: (packageName: String, signingCertSha256: String, webDomain: String) -> Unit
) {
    BackHandler(onBack = onBack)

    val view = LocalView.current
    val reduceMotion = rememberReduceMotion()
    var showPassword by remember { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showAliasDialog by remember { mutableStateOf(false) }

    val actionGate = rememberActionGateState(
        requireVerification = requireBiometricForActions,
        onVerifyMasterPassword = onVerifyMasterPassword,
        onResetTimer = onResetTimer
    )

    with(sharedTransitionScope) {
        val headerBoundsModifier = if (!reduceMotion && entry != null) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "entry_${entry.id}"),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = { _, _ ->
                    tween(durationMillis = 280, easing = FastOutSlowInEasing)
                }
            )
        } else {
            Modifier
        }

        val titleModifier = if (!reduceMotion && entry != null) {
            Modifier
                .sharedElement(
                    state = rememberSharedContentState(key = "entry_title_${entry.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = { _, _ ->
                        tween(durationMillis = 280, easing = FastOutSlowInEasing)
                    }
                )
                .skipToLookaheadSize()
        } else {
            Modifier
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    modifier = headerBoundsModifier,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    title = {
                        Text(
                            text = entry?.title ?: "Entry",
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = titleModifier
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("detail_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    actions = {
                        AutoLockTimerChip(
                            remainingSeconds = autoLockRemainingSeconds,
                            onResetClick = onResetTimer,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        if (entry != null) {
                            IconButton(
                                onClick = {
                                    actionGate.runProtectedAction(
                                        actionTitle = "Verify to Edit Entry",
                                        actionSubtitle = "Confirm identity before modifying ${entry.title}"
                                    ) {
                                        onEdit(entry.id)
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("detail_edit_button")
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit entry")
                            }
                            IconButton(
                                onClick = { confirmDelete = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("detail_delete_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete entry",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            if (entry == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Entry no longer available",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                return@Scaffold
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .widthIn(max = 720.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val hasCredentialCard = entry.secretCategory.isNotBlank() ||
                    entry.username.isNotBlank() ||
                    entry.password.isNotBlank() ||
                    entry.hasSecret()

                if (hasCredentialCard) {
                    DetailCardPanel {
                        var needsDivider = false

                        if (entry.secretCategory.isNotBlank()) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                overlineContent = {
                                    Text("SECRET TYPE", style = MonospaceTerminalLabelStyle)
                                },
                                headlineContent = { Text(entry.secretCategory) }
                            )
                            needsDivider = true
                        }

                        if (entry.username.isNotBlank()) {
                            if (needsDivider) DetailCardDivider()
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                overlineContent = {
                                    Text("USERNAME", style = MonospaceTerminalLabelStyle)
                                },
                                headlineContent = {
                                    SelectionContainer {
                                        Text(text = entry.username, style = MonospacePasswordStyle)
                                    }
                                },
                                trailingContent = {
                                    IconButton(
                                        onClick = {
                                            TerminalHaptics.confirm(view)
                                            onCopySensitive("Username", entry.username)
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("copy_username_button")
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy username")
                                    }
                                }
                            )
                            needsDivider = true
                        }

                        if (entry.password.isNotBlank()) {
                            if (needsDivider) DetailCardDivider()
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                overlineContent = {
                                    Text("PASSWORD", style = MonospaceTerminalLabelStyle)
                                },
                                headlineContent = {
                                    if (showPassword) {
                                        SelectionContainer {
                                            CipherRevealText(
                                                plaintext = entry.password,
                                                seedKey = "${entry.id}_pwd_reveal",
                                                style = MonospacePasswordStyle,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    } else {
                                        HackerAsciiCipherText(
                                            seedKey = "${entry.id}_pwd",
                                            length = 18,
                                            style = MonospacePasswordStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                trailingContent = {
                                    Row {
                                        IconButton(
                                            onClick = {
                                                if (showPassword) {
                                                    TerminalHaptics.tick(view)
                                                    showPassword = false
                                                } else {
                                                    actionGate.runProtectedAction(
                                                        actionTitle = "Reveal Password",
                                                        actionSubtitle = "Verify identity to reveal password for ${entry.title}"
                                                    ) {
                                                        TerminalHaptics.confirm(view)
                                                        showPassword = true
                                                    }
                                                }
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("toggle_password_visibility_button")
                                        ) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showPassword) "Hide password" else "Reveal password"
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                actionGate.runProtectedAction(
                                                    actionTitle = "Copy Password",
                                                    actionSubtitle = "Verify identity to copy password for ${entry.title}"
                                                ) {
                                                    TerminalHaptics.confirm(view)
                                                    onCopySensitive("Password", entry.password)
                                                }
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("copy_password_button")
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy password")
                                        }
                                    }
                                }
                            )
                            needsDivider = true
                        }

                        if (entry.hasSecret()) {
                            if (needsDivider) DetailCardDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "SECRET STRING (${entry.secretValue.length} chars)",
                                        style = MonospaceTerminalLabelStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row {
                                        IconButton(
                                            onClick = {
                                                if (showSecret) {
                                                    TerminalHaptics.tick(view)
                                                    showSecret = false
                                                } else {
                                                    actionGate.runProtectedAction(
                                                        actionTitle = "Reveal Secret Key",
                                                        actionSubtitle = "Verify identity to reveal ${entry.title}"
                                                    ) {
                                                        TerminalHaptics.confirm(view)
                                                        showSecret = true
                                                    }
                                                }
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("toggle_secret_visibility_button")
                                        ) {
                                            Icon(
                                                imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showSecret) "Hide secret" else "Reveal secret"
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                actionGate.runProtectedAction(
                                                    actionTitle = "Copy Secret Key",
                                                    actionSubtitle = "Verify identity to copy ${entry.title}"
                                                ) {
                                                    TerminalHaptics.confirm(view)
                                                    onCopySensitive("Secret key", entry.secretValue)
                                                }
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("copy_secret_button")
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy secret")
                                        }
                                    }
                                }

                                Surface(
                                    color = MaterialTheme.colorScheme.background,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (showSecret) {
                                        SelectionContainer {
                                            CipherRevealText(
                                                plaintext = entry.secretValue,
                                                seedKey = "${entry.id}_secret_reveal",
                                                style = MonospacePasswordStyle,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .padding(14.dp)
                                                    .testTag("revealed_secret_value")
                                            )
                                        }
                                    } else {
                                        HackerAsciiCipherText(
                                            seedKey = "${entry.id}_secret",
                                            length = 26,
                                            style = MonospacePasswordStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (entry.hasTotp()) {
                    val totp = remember(entry.totpSecret, entry.totpDigits, entry.totpPeriod, entry.totpAlgorithm, epochSeconds) {
                        TotpEngine.generateCode(
                            secretBase32 = entry.totpSecret,
                            digits = entry.totpDigits,
                            periodSeconds = entry.totpPeriod,
                            algorithm = entry.totpAlgorithm,
                            epochSeconds = epochSeconds
                        )
                    }
                    if (totp != null) {
                        val formatted = if (totp.code.length == 6) {
                            "${totp.code.substring(0, 3)} ${totp.code.substring(3)}"
                        } else {
                            totp.code
                        }
                        val barFraction by animateFloatAsState(
                            targetValue = (totp.remainingSeconds.toFloat() / totp.periodSeconds.coerceAtLeast(1))
                                .coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = if (reduceMotion) 0 else 250),
                            label = "totp_pill_bar"
                        )
                        DetailCardPanel {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                overlineContent = {
                                    Text(
                                        text = "2FA AUTHENTICATOR (${totp.remainingSeconds}s)",
                                        style = MonospaceTerminalLabelStyle
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = formatted,
                                        style = MonospaceTotpStyle,
                                        color = if (totp.remainingSeconds <= 5) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                },
                                leadingContent = {
                                    TotpProgressRing(
                                        remainingSeconds = totp.remainingSeconds,
                                        periodSeconds = totp.periodSeconds
                                    )
                                },
                                trailingContent = {
                                    IconButton(
                                        onClick = {
                                            actionGate.runProtectedAction(
                                                actionTitle = "Copy 2FA Code",
                                                actionSubtitle = "Verify identity to copy 2FA code for ${entry.title}"
                                            ) {
                                                TerminalHaptics.confirm(view)
                                                onCopySensitive("2FA code", totp.code)
                                            }
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("copy_totp_button")
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy 2FA code")
                                    }
                                }
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(barFraction)
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (totp.remainingSeconds <= 5) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
                                        )
                                )
                            }
                        }
                    }
                }

                val linkedApps = entry.linkedPackages()
                val hasMetadataCard = entry.hasPasskey() ||
                    entry.webDomain.isNotBlank() ||
                    linkedApps.isNotEmpty()

                if (hasMetadataCard) {
                    DetailCardPanel {
                        var needsDivider = false

                        if (entry.hasPasskey()) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                overlineContent = {
                                    Text("OFFLINE PASSKEY (ES256)", style = MonospaceTerminalLabelStyle)
                                },
                                headlineContent = { Text(entry.passkeyRpId) },
                                supportingContent = {
                                    Text(
                                        text = "Sign count: ${entry.passkeySignCount} · ID: ${entry.passkeyCredentialId.take(16)}…",
                                        style = MonospaceTerminalLabelStyle
                                    )
                                },
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Rounded.Fingerprint,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            )
                            needsDivider = true
                        }

                        if (entry.webDomain.isNotBlank()) {
                            if (needsDivider) DetailCardDivider()
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                overlineContent = {
                                    Text("WEBSITE ORIGIN", style = MonospaceTerminalLabelStyle)
                                },
                                headlineContent = { Text(entry.webDomain) }
                            )
                            needsDivider = true
                        }

                        if (linkedApps.isNotEmpty()) {
                            if (needsDivider) DetailCardDivider()
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                overlineContent = {
                                    Text(
                                        text = if (linkedApps.size == 1) "ANDROID APP" else "ANDROID APPS (${linkedApps.size})",
                                        style = MonospaceTerminalLabelStyle
                                    )
                                },
                                headlineContent = {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        linkedApps.forEach { pkg ->
                                            Text(text = pkg, style = MonospacePasswordStyle)
                                        }
                                    }
                                },
                                supportingContent = {
                                    if (entry.appSigningCertSha256.isNotBlank()) {
                                        Text(
                                            text = "SHA-256: ${entry.appSigningCertSha256.take(23)}…",
                                            style = MonospaceTerminalLabelStyle
                                        )
                                    }
                                },
                                trailingContent = {
                                    IconButton(
                                        onClick = { showAliasDialog = true },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Rounded.Link, contentDescription = "Link website domain alias")
                                    }
                                }
                            )
                        }
                    }
                }

                if (entry.notes.isNotBlank()) {
                    DetailCardPanel {
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            overlineContent = {
                                Text("NOTES", style = MonospaceTerminalLabelStyle)
                            },
                            headlineContent = {
                                SelectionContainer {
                                    Text(entry.notes)
                                }
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (confirmDelete && entry != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete ${entry.title}?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "This removes the entry permanently from your local vault.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        confirmDelete = false
                        actionGate.runProtectedAction(
                            actionTitle = "Confirm Deletion",
                            actionSubtitle = "Verify identity to permanently delete ${entry.title}"
                        ) {
                            TerminalHaptics.reject(view)
                            onDelete(entry.id)
                        }
                    },
                    modifier = Modifier.testTag("confirm_delete_entry_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAliasDialog && entry != null) {
        val linkedApps = entry.linkedPackages()
        var aliasDomain by remember { mutableStateOf(entry.webDomain) }
        AlertDialog(
            onDismissRequest = { showAliasDialog = false },
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Link App to Website", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Allow ${linkedApps.joinToString(", ")} to match credentials for this website domain offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = aliasDomain,
                        onValueChange = { aliasDomain = it },
                        label = { Text("Website domain (e.g. github.com)") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(8.dp),
                    onClick = {
                        val certs = entry.linkedSigningCerts()
                        linkedApps.forEachIndexed { idx, pkg ->
                            val cert = certs.getOrNull(idx).orEmpty()
                            onLinkDomainAlias(pkg, cert, aliasDomain)
                        }
                        showAliasDialog = false
                    }
                ) {
                    Text("Link")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAliasDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DetailCardPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

@Composable
private fun DetailCardDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

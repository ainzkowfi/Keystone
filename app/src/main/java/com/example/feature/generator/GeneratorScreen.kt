package com.example.feature.generator

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.crypto.GeneratorMode
import com.example.core.crypto.PasswordGenerator
import com.example.core.crypto.PasswordOptions
import com.example.feature.vault.AutoLockTimerChip
import com.example.feature.vault.TerminalHaptics
import com.example.feature.vault.rememberReduceMotion
import com.example.ui.theme.MonospacePasswordStyle
import com.example.ui.theme.MonospaceTerminalLabelStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneratorScreen(
    options: PasswordOptions,
    generatedPassword: String,
    autoLockRemainingSeconds: Int?,
    onResetTimer: () -> Unit,
    onOptionsChange: (PasswordOptions) -> Unit,
    onRegenerate: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Generator",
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .widthIn(max = 640.dp)
        ) {
            GeneratorControls(
                options = options,
                generatedPassword = generatedPassword,
                onOptionsChange = onOptionsChange,
                onRegenerate = onRegenerate,
                primaryActionLabel = "Copy Password",
                onPrimaryAction = { onCopy(generatedPassword) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordGeneratorSheet(
    options: PasswordOptions,
    generatedPassword: String,
    onOptionsChange: (PasswordOptions) -> Unit,
    onRegenerate: () -> Unit,
    onUsePassword: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Generate Password",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(12.dp))
            GeneratorControls(
                options = options,
                generatedPassword = generatedPassword,
                onOptionsChange = onOptionsChange,
                onRegenerate = onRegenerate,
                primaryActionLabel = "Use Password",
                onPrimaryAction = { onUsePassword(generatedPassword) }
            )
        }
    }
}

@Composable
fun GeneratorControls(
    options: PasswordOptions,
    generatedPassword: String,
    onOptionsChange: (PasswordOptions) -> Unit,
    onRegenerate: () -> Unit,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit
) {
    val view = LocalView.current
    val reduceMotion = rememberReduceMotion()
    val entropyBits = remember(generatedPassword) {
        val chars = generatedPassword.toCharArray()
        val bits = PasswordGenerator.estimateEntropyBits(chars)
        chars.fill('\u0000')
        bits
    }
    val strength = PasswordGenerator.rateStrength(entropyBits)
    val strengthFraction by animateFloatAsState(
        targetValue = (entropyBits / 128.0).toFloat().coerceIn(0.15f, 1f),
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 250),
        label = "strength_bar_fraction"
    )

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = generatedPassword,
                    style = MonospacePasswordStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("generated_password_preview")
                )
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(strengthFraction)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${entropyBits.toInt()} bits · ${strength.label}",
                    style = MonospaceTerminalLabelStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    TerminalHaptics.tick(view)
                    onRegenerate()
                },
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("regenerate_password_button")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Regenerate")
            }
            Button(
                onClick = {
                    TerminalHaptics.confirm(view)
                    onPrimaryAction()
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("use_or_copy_password_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(primaryActionLabel)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val charsSelected = options.mode == GeneratorMode.CHARACTERS
            FilterChip(
                selected = charsSelected,
                onClick = {
                    TerminalHaptics.tick(view)
                    onOptionsChange(options.copy(mode = GeneratorMode.CHARACTERS))
                },
                shape = CircleShape,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = charsSelected,
                    borderColor = MaterialTheme.colorScheme.outline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary
                ),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                ),
                label = { Text("Characters") },
                modifier = Modifier.testTag("mode_characters_chip")
            )
            val phraseSelected = options.mode == GeneratorMode.PASSPHRASE
            FilterChip(
                selected = phraseSelected,
                onClick = {
                    TerminalHaptics.tick(view)
                    onOptionsChange(options.copy(mode = GeneratorMode.PASSPHRASE))
                },
                shape = CircleShape,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = phraseSelected,
                    borderColor = MaterialTheme.colorScheme.outline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary
                ),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                ),
                label = { Text("Passphrase") },
                modifier = Modifier.testTag("mode_passphrase_chip")
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (options.mode == GeneratorMode.CHARACTERS) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Length", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${options.length}",
                                style = MonospaceTerminalLabelStyle,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = options.length.toFloat(),
                            onValueChange = { raw ->
                                val next = raw.roundToInt()
                                if (next != options.length) {
                                    TerminalHaptics.tick(view)
                                    onOptionsChange(options.copy(length = next))
                                }
                            },
                            valueRange = 8f..48f
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)

                    GeneratorSwitchRow(
                        label = "Uppercase (A-Z)",
                        checked = options.includeUppercase,
                        onCheckedChange = {
                            TerminalHaptics.toggle(view, it)
                            onOptionsChange(options.copy(includeUppercase = it))
                        }
                    )
                    GeneratorSwitchRow(
                        label = "Lowercase (a-z)",
                        checked = options.includeLowercase,
                        onCheckedChange = {
                            TerminalHaptics.toggle(view, it)
                            onOptionsChange(options.copy(includeLowercase = it))
                        }
                    )
                    GeneratorSwitchRow(
                        label = "Digits (0-9)",
                        checked = options.includeDigits,
                        onCheckedChange = {
                            TerminalHaptics.toggle(view, it)
                            onOptionsChange(options.copy(includeDigits = it))
                        }
                    )
                    GeneratorSwitchRow(
                        label = "Symbols (!@#\$…)",
                        checked = options.includeSymbols,
                        onCheckedChange = {
                            TerminalHaptics.toggle(view, it)
                            onOptionsChange(options.copy(includeSymbols = it))
                        }
                    )
                    GeneratorSwitchRow(
                        label = "Exclude ambiguous (0, O, 1, l, I)",
                        checked = options.excludeAmbiguous,
                        onCheckedChange = {
                            TerminalHaptics.toggle(view, it)
                            onOptionsChange(options.copy(excludeAmbiguous = it))
                        }
                    )
                } else {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Word count", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${options.wordCount}",
                                style = MonospaceTerminalLabelStyle,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = options.wordCount.toFloat(),
                            onValueChange = { raw ->
                                val next = raw.roundToInt()
                                if (next != options.wordCount) {
                                    TerminalHaptics.tick(view)
                                    onOptionsChange(options.copy(wordCount = next))
                                }
                            },
                            valueRange = 3f..10f
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                    GeneratorSwitchRow(
                        label = "Capitalize words",
                        checked = options.capitalizeWords,
                        onCheckedChange = {
                            TerminalHaptics.toggle(view, it)
                            onOptionsChange(options.copy(capitalizeWords = it))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneratorSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

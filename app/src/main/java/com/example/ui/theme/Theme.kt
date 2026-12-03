package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val KeystoneTerminalColorScheme = darkColorScheme(
    primary = PhosphorEmerald,
    onPrimary = OnPhosphorEmerald,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = OnEmeraldContainer,
    secondary = ElectricCyan,
    onSecondary = OnElectricCyan,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = OnCyanContainer,
    tertiary = AmberWarning,
    onTertiary = OnAmberWarning,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = OnAmberContainer,
    error = CrimsonError,
    onError = OnCrimsonError,
    errorContainer = CrimsonContainer,
    onErrorContainer = OnCrimsonContainer,
    background = ObsidianBackground,
    onBackground = TerminalTextPrimary,
    surface = SlateSurface,
    onSurface = TerminalTextPrimary,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TerminalTextMuted,
    outline = SlateOutline,
    outlineVariant = HairlineOutlineVariant
)

@Composable
fun KeystoneTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = KeystoneTerminalColorScheme,
        typography = KeystoneTypography,
        content = content
    )
}

package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val EmberLightColorScheme = lightColorScheme(
    primary = EmberTerracotta,
    onPrimary = EmberLightBackground,
    primaryContainer = EmberLightPrimaryContainer,
    onPrimaryContainer = EmberLightOnPrimaryContainer,
    secondary = EmberLightTextSecondary,
    onSecondary = EmberLightBackground,
    secondaryContainer = EmberLightSurfaceRaised,
    onSecondaryContainer = EmberLightTextPrimary,
    tertiary = EmberAmber,
    onTertiary = EmberLightTextPrimary,
    tertiaryContainer = EmberLightTertiaryContainer,
    onTertiaryContainer = EmberLightOnTertiaryContainer,
    error = EmberError,
    onError = EmberLightBackground,
    errorContainer = EmberLightErrorContainer,
    onErrorContainer = EmberLightOnErrorContainer,
    background = EmberLightBackground,
    onBackground = EmberLightTextPrimary,
    surface = EmberLightSurface,
    onSurface = EmberLightTextPrimary,
    surfaceVariant = EmberLightSurfaceRaised,
    onSurfaceVariant = EmberLightTextSecondary,
    surfaceContainerLowest = EmberLightBackground,
    surfaceContainerLow = EmberLightSurface,
    surfaceContainer = EmberLightSurface,
    surfaceContainerHigh = EmberLightSurfaceRaised,
    surfaceContainerHighest = EmberLightSurfaceRaised,
    outline = EmberLightBorder,
    outlineVariant = EmberLightBorder
)

private val EmberDarkColorScheme = darkColorScheme(
    primary = EmberDarkPrimary,
    onPrimary = EmberDarkOnPrimary,
    primaryContainer = EmberDarkPrimaryContainer,
    onPrimaryContainer = EmberDarkOnPrimaryContainer,
    secondary = EmberDarkSecondary,
    onSecondary = EmberDarkOnSecondary,
    secondaryContainer = EmberDarkSecondaryContainer,
    onSecondaryContainer = EmberDarkOnSecondaryContainer,
    tertiary = EmberDarkTertiary,
    onTertiary = EmberDarkOnTertiary,
    tertiaryContainer = EmberDarkTertiaryContainer,
    onTertiaryContainer = EmberDarkOnTertiaryContainer,
    error = EmberDarkError,
    onError = EmberDarkOnError,
    errorContainer = EmberDarkErrorContainer,
    onErrorContainer = EmberDarkOnErrorContainer,
    background = EmberDarkBackground,
    onBackground = EmberDarkTextPrimary,
    surface = EmberDarkSurface,
    onSurface = EmberDarkTextPrimary,
    surfaceVariant = EmberDarkSurfaceRaised,
    onSurfaceVariant = EmberDarkTextSecondary,
    surfaceContainerLowest = EmberDarkBackground,
    surfaceContainerLow = EmberDarkSurface,
    surfaceContainer = EmberDarkSurface,
    surfaceContainerHigh = EmberDarkSurfaceRaised,
    surfaceContainerHighest = EmberDarkSurfaceRaised,
    outline = EmberDarkBorder,
    outlineVariant = EmberDarkBorder
)

val EmberShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

@Composable
fun KeystoneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) EmberDarkColorScheme else EmberLightColorScheme,
        typography = KeystoneTypography,
        shapes = EmberShapes,
        content = content
    )
}

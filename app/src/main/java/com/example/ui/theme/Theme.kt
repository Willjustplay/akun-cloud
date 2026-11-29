package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ObsidianDarkColorScheme = darkColorScheme(
    primary = VaultEmerald,
    onPrimary = Color(0xFF022C22),
    primaryContainer = VaultEmeraldDark,
    onPrimaryContainer = VaultEmeraldLight,
    secondary = SyncCyan,
    onSecondary = Color(0xFF082F49),
    secondaryContainer = SyncCyanDark,
    onSecondaryContainer = SyncCyanLight,
    tertiary = WarningAmber,
    onTertiary = Color(0xFF291202),
    tertiaryContainer = WarningAmberDark,
    onTertiaryContainer = Color(0xFFFDE68A),
    error = DangerCrimson,
    onError = Color(0xFF450A0A),
    errorContainer = DangerCrimsonDark,
    onErrorContainer = Color(0xFFFECACA),
    background = ObsidianBackground,
    onBackground = TextChalk,
    surface = ObsidianSurface,
    onSurface = TextChalk,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = TextMutedSteel,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = Color(0xFF28344B),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant
)

val ObsidianShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ObsidianVaultTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ObsidianDarkColorScheme,
        typography = ObsidianTypography,
        shapes = ObsidianShapes,
        content = content
    )
}

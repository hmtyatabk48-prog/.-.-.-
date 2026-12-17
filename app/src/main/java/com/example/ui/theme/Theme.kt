package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SentinelDarkColorScheme = darkColorScheme(
    primary = PhosphorCyan,
    onPrimary = VoidObsidian,
    primaryContainer = PhosphorCyanDark,
    onPrimaryContainer = PhosphorCyan,
    secondary = RadarBlue,
    onSecondary = VoidObsidian,
    secondaryContainer = RadarBlueDark,
    onSecondaryContainer = RadarBlue,
    tertiary = AmberTarget,
    onTertiary = VoidObsidian,
    tertiaryContainer = AmberTargetDark,
    onTertiaryContainer = AmberTarget,
    error = CrimsonAlert,
    onError = VoidObsidian,
    errorContainer = CrimsonAlertDark,
    onErrorContainer = CrimsonAlert,
    background = VoidObsidian,
    onBackground = TextPrimary,
    surface = TacticalSurface,
    onSurface = TextPrimary,
    surfaceVariant = TacticalPanel,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = VoidObsidian,
    surfaceContainerLow = TacticalSurface,
    surfaceContainer = TacticalPanel,
    surfaceContainerHigh = TacticalElevated,
    surfaceContainerHighest = TacticalHighest,
    outline = GridBorder,
    outlineVariant = GridBorderBright
)

val SentinelShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

@Composable
fun SentinelOpticsTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SentinelDarkColorScheme,
        typography = SentinelTypography,
        shapes = SentinelShapes,
        content = content
    )
}

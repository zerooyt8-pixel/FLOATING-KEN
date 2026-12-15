package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ObsidianCopperColorScheme = darkColorScheme(
    primary = CopperPrimary,
    onPrimary = ObsidianBlack,
    primaryContainer = DeepCopperContainer,
    onPrimaryContainer = AmberGold,
    secondary = AmberGold,
    onSecondary = ObsidianBlack,
    secondaryContainer = WarmChestnut,
    onSecondaryContainer = CreamText,
    tertiary = BurnishedCopper,
    onTertiary = CreamText,
    background = ObsidianBlack,
    onBackground = CreamText,
    surface = EspressoDark,
    onSurface = CreamText,
    surfaceVariant = RoastedUmber,
    onSurfaceVariant = SandText,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = EspressoDark,
    surfaceContainer = RoastedUmber,
    surfaceContainerHigh = WarmChestnut,
    surfaceContainerHighest = BronzeElevated,
    outline = OutlineBark,
    outlineVariant = ColorTokens.SubtleBorder,
    error = CoralAlert,
    onError = ObsidianBlack,
)

private val EspressoBronzeColorScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = ObsidianBlack,
    primaryContainer = BurnishedCopper,
    onPrimaryContainer = CreamText,
    secondary = CopperPrimary,
    onSecondary = ObsidianBlack,
    secondaryContainer = BronzeElevated,
    onSecondaryContainer = CreamText,
    tertiary = BurnishedCopper,
    onTertiary = CreamText,
    background = EspressoDark,
    onBackground = CreamText,
    surface = RoastedUmber,
    onSurface = CreamText,
    surfaceVariant = WarmChestnut,
    onSurfaceVariant = SandText,
    surfaceContainerLowest = EspressoDark,
    surfaceContainerLow = RoastedUmber,
    surfaceContainer = WarmChestnut,
    surfaceContainerHigh = BronzeElevated,
    surfaceContainerHighest = OutlineBark,
    outline = OutlineBark,
    outlineVariant = ColorTokens.SubtleBorder,
    error = CoralAlert,
    onError = ObsidianBlack,
)

object ColorTokens {
    val SubtleBorder = androidx.compose.ui.graphics.Color(0x40D98A4E)
    val CopperBorderBright = androidx.compose.ui.graphics.Color(0x88F4C584)
    val ReadyEmerald = EmeraldReady
    val WarningGold = AmberWarning
}

val FloatingKenShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun FloatingKenTheme(
    useEspressoVariant: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = if (useEspressoVariant) EspressoBronzeColorScheme else ObsidianCopperColorScheme
    MaterialTheme(
        colorScheme = scheme,
        typography = FloatingKenTypography,
        shapes = FloatingKenShapes,
        content = content,
    )
}

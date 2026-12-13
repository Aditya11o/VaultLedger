package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

@Immutable
data class VaultExtendedColors(
    val isDark: Boolean,
    val positive: Color,
    val positiveContainer: Color,
    val onPositiveContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val onInfoContainer: Color,
    val surfaceElevated: Color,
    val borderSubtle: Color,
    val borderStrong: Color,
    val heroStart: Color,
    val heroMid: Color,
    val heroEnd: Color,
    val heroAccent: Color,
    val heroBorder: Color,
    val heroTextPrimary: Color,
    val heroTextSecondary: Color
)

private val DarkExtendedColors = VaultExtendedColors(
    isDark = true,
    positive = EmeraldDark,
    positiveContainer = EmeraldContainerDark,
    onPositiveContainer = EmeraldOnContainerDark,
    warning = WarningDark,
    warningContainer = WarningContainerDark,
    onWarningContainer = WarningOnContainerDark,
    info = SapphireDark,
    infoContainer = SapphireContainerDark,
    onInfoContainer = SapphireOnContainerDark,
    surfaceElevated = ObsidianSurfaceElevated,
    borderSubtle = ObsidianBorder,
    borderStrong = ObsidianBorderStrong,
    heroStart = HeroObsidianStart,
    heroMid = HeroObsidianMid,
    heroEnd = HeroObsidianEnd,
    heroAccent = EmeraldDark,
    heroBorder = HeroObsidianBorder,
    heroTextPrimary = HeroObsidianTextPrimary,
    heroTextSecondary = HeroObsidianTextSecondary
)

private val LightExtendedColors = VaultExtendedColors(
    isDark = false,
    positive = EmeraldLight,
    positiveContainer = EmeraldContainerLight,
    onPositiveContainer = EmeraldOnContainerLight,
    warning = WarningLight,
    warningContainer = WarningContainerLight,
    onWarningContainer = WarningOnContainerLight,
    info = SapphireLight,
    infoContainer = SapphireContainerLight,
    onInfoContainer = SapphireOnContainerLight,
    surfaceElevated = PorcelainSurfaceElevated,
    borderSubtle = PorcelainBorder,
    borderStrong = PorcelainBorderStrong,
    heroStart = HeroObsidianStart,
    heroMid = HeroObsidianMid,
    heroEnd = HeroObsidianEnd,
    heroAccent = EmeraldDark,
    heroBorder = HeroObsidianBorder,
    heroTextPrimary = HeroObsidianTextPrimary,
    heroTextSecondary = HeroObsidianTextSecondary
)

val LocalVaultExtendedColors = staticCompositionLocalOf { DarkExtendedColors }

object VaultTheme {
    val colors: VaultExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalVaultExtendedColors.current
}

private val VaultDarkColorScheme = darkColorScheme(
    primary = EmeraldDark,
    onPrimary = EmeraldOnPrimaryDark,
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = EmeraldOnContainerDark,
    secondary = SlateMintDark,
    onSecondary = SlateMintOnDark,
    secondaryContainer = SlateMintContainerDark,
    onSecondaryContainer = SlateMintOnContainerDark,
    tertiary = SapphireDark,
    onTertiary = SapphireOnDark,
    tertiaryContainer = SapphireContainerDark,
    onTertiaryContainer = SapphireOnContainerDark,
    error = DangerDark,
    onError = DangerOnDark,
    errorContainer = DangerContainerDark,
    onErrorContainer = DangerOnContainerDark,
    background = ObsidianBackground,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = ObsidianTextSecondary,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = Color(0xFF2B3240),
    outline = ObsidianBorderStrong,
    outlineVariant = ObsidianBorder
)

private val VaultLightColorScheme = lightColorScheme(
    primary = EmeraldLight,
    onPrimary = EmeraldOnPrimaryLight,
    primaryContainer = EmeraldContainerLight,
    onPrimaryContainer = EmeraldOnContainerLight,
    secondary = SlateMintLight,
    onSecondary = SlateMintOnLight,
    secondaryContainer = SlateMintContainerLight,
    onSecondaryContainer = SlateMintOnContainerLight,
    tertiary = SapphireLight,
    onTertiary = SapphireOnLight,
    tertiaryContainer = SapphireContainerLight,
    onTertiaryContainer = SapphireOnContainerLight,
    error = DangerLight,
    onError = DangerOnLight,
    errorContainer = DangerContainerLight,
    onErrorContainer = DangerOnContainerLight,
    background = PorcelainBackground,
    onBackground = PorcelainTextPrimary,
    surface = PorcelainSurface,
    onSurface = PorcelainTextPrimary,
    surfaceVariant = PorcelainSurfaceElevated,
    onSurfaceVariant = PorcelainTextSecondary,
    surfaceContainerLowest = PorcelainSurface,
    surfaceContainerLow = PorcelainBackground,
    surfaceContainer = PorcelainSurfaceElevated,
    surfaceContainerHigh = PorcelainSurfaceHighest,
    surfaceContainerHighest = Color(0xFFDDE4EE),
    outline = PorcelainBorderStrong,
    outlineVariant = PorcelainBorder
)

val VaultShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VaultLedgerTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) VaultDarkColorScheme else VaultLightColorScheme
    val extendedColors = if (useDark) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalVaultExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VaultTypography,
            shapes = VaultShapes,
            content = content
        )
    }
}

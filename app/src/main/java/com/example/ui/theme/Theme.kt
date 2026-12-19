package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

enum class VaultWindowWidthClass {
    COMPACT_SMALL, // < 360dp (small/narrow phones)
    COMPACT,       // 360dp..599dp (standard & large phones)
    MEDIUM,        // 600dp..839dp (foldables, portrait tablets, landscape phones)
    EXPANDED       // >= 840dp (large tablets, desktop/ChromeOS)
}

@Immutable
data class VaultResponsiveMetrics(
    val widthClass: VaultWindowWidthClass = VaultWindowWidthClass.COMPACT,
    val availableWidth: Dp = 392.dp,
    val availableHeight: Dp = 800.dp,
    val fontScale: Float = 1f,
    val screenHorizontalPadding: Dp = 16.dp,
    val screenVerticalPadding: Dp = 14.dp,
    val cardPadding: Dp = 16.dp,
    val heroPadding: Dp = 20.dp,
    val sectionGap: Dp = 16.dp,
    val maxContentWidth: Dp = 680.dp
) {
    val isSmallWidth: Boolean get() = widthClass == VaultWindowWidthClass.COMPACT_SMALL
    val isShortHeight: Boolean get() = availableHeight < 600.dp
    val isLargeFont: Boolean get() = fontScale > 1.2f
    val useNavigationRail: Boolean get() = widthClass == VaultWindowWidthClass.MEDIUM || widthClass == VaultWindowWidthClass.EXPANDED
    val isExpanded: Boolean get() = widthClass == VaultWindowWidthClass.EXPANDED
    val shouldStackCompactPairs: Boolean get() = availableWidth < 340.dp || fontScale > 1.25f

    companion object {
        fun fromConstraints(
            maxWidth: Dp,
            maxHeight: Dp,
            fontScale: Float
        ): VaultResponsiveMetrics {
            val widthClass = when {
                maxWidth < 360.dp -> VaultWindowWidthClass.COMPACT_SMALL
                maxWidth < 600.dp -> VaultWindowWidthClass.COMPACT
                maxWidth < 840.dp -> VaultWindowWidthClass.MEDIUM
                else -> VaultWindowWidthClass.EXPANDED
            }
            val isShort = maxHeight < 600.dp
            return VaultResponsiveMetrics(
                widthClass = widthClass,
                availableWidth = maxWidth,
                availableHeight = maxHeight,
                fontScale = fontScale,
                screenHorizontalPadding = when (widthClass) {
                    VaultWindowWidthClass.COMPACT_SMALL -> 12.dp
                    VaultWindowWidthClass.COMPACT -> 16.dp
                    VaultWindowWidthClass.MEDIUM -> 20.dp
                    VaultWindowWidthClass.EXPANDED -> 24.dp
                },
                screenVerticalPadding = if (isShort) 10.dp else 14.dp,
                cardPadding = if (widthClass == VaultWindowWidthClass.COMPACT_SMALL) 13.dp else 16.dp,
                heroPadding = if (widthClass == VaultWindowWidthClass.COMPACT_SMALL || isShort) 16.dp else 20.dp,
                sectionGap = if (widthClass == VaultWindowWidthClass.COMPACT_SMALL || isShort) 12.dp else 16.dp,
                maxContentWidth = when (widthClass) {
                    VaultWindowWidthClass.EXPANDED -> 880.dp
                    VaultWindowWidthClass.MEDIUM -> 720.dp
                    else -> 680.dp
                }
            )
        }
    }
}

val LocalVaultResponsiveMetrics = staticCompositionLocalOf { VaultResponsiveMetrics() }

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

    val metrics: VaultResponsiveMetrics
        @Composable
        @ReadOnlyComposable
        get() = LocalVaultResponsiveMetrics.current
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
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

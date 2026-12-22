package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BudgetAlert
import com.example.data.BudgetAlertSeverity
import com.example.security.TotpManager
import com.example.security.TotpSecretStatus
import com.example.ui.SensitiveAction
import com.example.ui.animation.EmptyStateAnimation
import com.example.ui.animation.LoadingAnimation
import com.example.ui.animation.SuccessAnimation
import com.example.ui.animation.VaultFeedbackTone
import com.example.ui.animation.VaultLottieAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.animation.VaultMotionClassifier
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.VaultTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Standardized VaultLedger spacing, radius, and sizing design tokens.
 */
object VaultSpacing {
    val ScreenHorizontal: Dp = 16.dp
    val ScreenVertical: Dp = 14.dp
    val CardPadding: Dp = 16.dp
    val CardPaddingHero: Dp = 20.dp
    val SectionGap: Dp = 16.dp
    val ElementGap: Dp = 10.dp
    val CompactGap: Dp = 8.dp
    val ButtonMinHeight: Dp = 48.dp
    val PrimaryCtaMinHeight: Dp = 52.dp
    val BottomClearance: Dp = 92.dp
    val ButtonCornerRadius: Dp = 14.dp
    val InputCornerRadius: Dp = 14.dp
    val ButtonContentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
}

val VaultInputShape = RoundedCornerShape(VaultSpacing.InputCornerRadius)

@Composable
fun vaultTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = VaultTheme.colors.borderStrong,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary
)

val CategoryIconOptions: List<Pair<String, ImageVector>> = listOf(
    "restaurant" to Icons.Filled.Restaurant,
    "shopping_cart" to Icons.Filled.ShoppingCart,
    "directions_car" to Icons.Filled.DirectionsCar,
    "home" to Icons.Filled.Home,
    "favorite" to Icons.Filled.Favorite,
    "shopping_bag" to Icons.Filled.ShoppingBag,
    "flight" to Icons.Filled.Flight,
    "movie" to Icons.Filled.Movie,
    "school" to Icons.Filled.School,
    "work" to Icons.Filled.Work,
    "pets" to Icons.Filled.Pets,
    "wallet" to Icons.Filled.AccountBalanceWallet,
    "category" to Icons.Filled.Category
)

val CategoryColorHexOptions: List<String> = listOf(
    "#36C98F",
    "#138A62",
    "#5EA2FF",
    "#F2B94B",
    "#F16B70",
    "#A78BFA",
    "#2DD4BF",
    "#F97316"
)

fun categoryIconFor(key: String): ImageVector {
    return CategoryIconOptions.firstOrNull { it.first == key }?.second ?: Icons.Filled.Category
}

fun parseHexColor(hex: String, fallback: Color = Color(0xFF36C98F)): Color {
    return runCatching {
        val cleaned = hex.removePrefix("#")
        Color(android.graphics.Color.parseColor("#$cleaned"))
    }.getOrDefault(fallback)
}

@Composable
fun VaultCard(
    modifier: Modifier = Modifier,
    accentBorder: Color? = null,
    elevated: Boolean = false,
    content: @Composable () -> Unit
) {
    val vaultColors = VaultTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (elevated) vaultColors.surfaceElevated else MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = if (vaultColors.isDark) 0.dp else 1.dp,
        border = BorderStroke(
            width = 1.dp,
            color = accentBorder ?: vaultColors.borderSubtle
        )
    ) {
        content()
    }
}

/**
 * Single-line, centered primary action button with guaranteed minimum touch height
 * and zero unwanted multi-line wrapping across compact 320dp-360dp devices.
 */
@Composable
fun VaultPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    minHeight: Dp = VaultSpacing.ButtonMinHeight,
    colors: ButtonColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    )
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp
        ),
        shape = RoundedCornerShape(VaultSpacing.ButtonCornerRadius),
        contentPadding = VaultSpacing.ButtonContentPadding,
        modifier = modifier.heightIn(min = minHeight)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Subtle emerald-tinted secondary CTA button for high-polish fintech actions.
 */
@Composable
fun VaultTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    minHeight: Dp = VaultSpacing.ButtonMinHeight,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        shape = RoundedCornerShape(VaultSpacing.ButtonCornerRadius),
        contentPadding = VaultSpacing.ButtonContentPadding,
        modifier = modifier.heightIn(min = minHeight)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Single-line, centered outlined action button matching VaultPrimaryButton metrics.
 */
@Composable
fun VaultOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    minHeight: Dp = VaultSpacing.ButtonMinHeight,
    borderColor: Color = VaultTheme.colors.borderStrong,
    contentColor: Color = MaterialTheme.colorScheme.onSurface
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
        shape = RoundedCornerShape(VaultSpacing.ButtonCornerRadius),
        contentPadding = VaultSpacing.ButtonContentPadding,
        modifier = modifier.heightIn(min = minHeight)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Institutional pill filter chip with consistent emerald selection state.
 */
@Composable
fun VaultFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null
) {
    val vaultColors = VaultTheme.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = leadingIcon,
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surface,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.primary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = vaultColors.borderSubtle,
            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
            borderWidth = 1.dp,
            selectedBorderWidth = 1.dp
        ),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        },
        modifier = modifier
    )
}

/**
 * Consistent monogram avatar for Friends, Splits, and Vault profile surfaces.
 */
@Composable
fun VaultAvatar(
    name: String,
    size: Dp = 42.dp,
    accentColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        VaultTheme.colors.info,
        Color(0xFFA78BFA),
        Color(0xFF2DD4BF),
        VaultTheme.colors.warning
    )
    val resolvedAccent = accentColor ?: palette[abs(name.hashCode()) % palette.size]
    val initials = remember(name) {
        val parts = name.trim().split(" ").filter { it.isNotBlank() }
        when {
            parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase()
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "VL"
        }
    }
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(size * 0.34f),
        color = resolvedAccent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, resolvedAccent.copy(alpha = 0.32f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = initials,
                fontFamily = DisplayFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.34f).sp,
                color = resolvedAccent,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Clean semantic status badge pill used across Overview, Splits, Lending, and Security screens.
 */
@Composable
fun VaultStatusBadge(
    label: String,
    tint: Color,
    containerColor: Color = tint.copy(alpha = 0.13f),
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Reusable empty-state card with crisp visual hierarchy, optional subtle Lottie vector
 * illustration, and optional primary action button.
 */
@Composable
fun VaultEmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    lottieAsset: VaultLottieAsset? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    VaultCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (lottieAsset != null) {
                EmptyStateAnimation(
                    asset = lottieAsset,
                    size = 76.dp
                )
            } else {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onActionClick != null) {
                Spacer(modifier = Modifier.height(4.dp))
                VaultPrimaryButton(
                    text = actionLabel,
                    onClick = onActionClick,
                    minHeight = 44.dp
                )
            }
        }
    }
}

/**
 * Institutional fintech snackbar featuring a subtle one-shot Lottie confirmation or error
 * micro-animation without interrupting user flow.
 */
@Composable
fun VaultMotionSnackbar(
    snackbarData: SnackbarData,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val message = snackbarData.visuals.message
    val tone = remember(message) { VaultMotionClassifier.classifyMessage(message) }
    val accentBorder = when (tone) {
        VaultFeedbackTone.SUCCESS -> MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
        VaultFeedbackTone.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.48f)
        VaultFeedbackTone.NEUTRAL -> vaultColors.borderStrong
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("vault_motion_snackbar"),
        shape = RoundedCornerShape(16.dp),
        color = vaultColors.surfaceElevated,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, accentBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (tone) {
                VaultFeedbackTone.SUCCESS -> SuccessAnimation(
                    size = 26.dp,
                    tintOverride = MaterialTheme.colorScheme.primary
                )
                VaultFeedbackTone.ERROR -> VaultLottieAnimation(
                    asset = VaultLottieAsset.ERROR_ALERT,
                    size = 26.dp,
                    tintOverride = MaterialTheme.colorScheme.error
                )
                VaultFeedbackTone.NEUTRAL -> Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            snackbarData.visuals.actionLabel?.let { actionLabel ->
                TextButton(onClick = { snackbarData.performAction() }) {
                    Text(
                        text = actionLabel,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * Adapts a pair of equal-weight action buttons cleanly: side-by-side on standard screens,
 * automatically stacking vertically on narrow (< 300dp) containers or large accessibility font scales.
 */
@Composable
fun ResponsiveButtonPair(
    modifier: Modifier = Modifier,
    spacing: Dp = VaultSpacing.ElementGap,
    stackBelowWidth: Dp = 296.dp,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val shouldStack = maxWidth < stackBelowWidth || fontScale > 1.25f
        if (shouldStack) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing)
            ) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Scales tabular display financial values cleanly so long amounts never wrap or break card layouts.
 */
@Composable
fun FittedAmountText(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    baseFontSize: TextUnit = 32.sp,
    minFontSize: TextUnit = 20.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    textAlign: TextAlign = TextAlign.Start,
    modifier: Modifier = Modifier
) {
    val metrics = VaultTheme.metrics
    val widthFactor = if (metrics.isSmallWidth) 0.90f else 1f
    val fontScaleFactor = if (metrics.fontScale > 1.25f) 0.90f else 1f
    val lengthFactor = when {
        text.length >= 14 -> 0.72f
        text.length >= 11 -> 0.80f
        text.length >= 9 -> 0.90f
        else -> 1f
    }
    val computedSize = (baseFontSize.value * widthFactor * fontScaleFactor * lengthFactor)
        .coerceAtLeast(minFontSize.value)
        .sp
    Text(
        text = text,
        style = TextStyle(
            fontFamily = DisplayFontFamily,
            fontWeight = fontWeight,
            fontSize = computedSize,
            lineHeight = (computedSize.value * 1.15f).sp,
            letterSpacing = (-0.5).sp,
            fontFeatureSettings = "tnum"
        ),
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = textAlign,
        modifier = modifier
    )
}

@Composable
fun VaultSectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = if (trailing != null) 8.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun SecurityPill(
    label: String,
    icon: ImageVector = Icons.Filled.Lock,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.34f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BudgetAlertBanner(
    alert: BudgetAlert,
    modifier: Modifier = Modifier
) {
    val isExceeded = alert.severity == BudgetAlertSeverity.EXCEEDED
    val vaultColors = VaultTheme.colors
    val containerColor = if (isExceeded) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        vaultColors.warningContainer
    }
    val contentColor = if (isExceeded) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        vaultColors.onWarningContainer
    }
    val accentColor = if (isExceeded) {
        MaterialTheme.colorScheme.error
    } else {
        vaultColors.warning
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("budget_alert_banner"),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.38f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = "Budget Alert",
                    tint = accentColor,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = alert.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.88f)
                )
            }
        }
    }
}

@Composable
fun VaultKeyLockedBanner(
    reason: String,
    actionLabel: String = "Restore Key",
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("vault_key_locked_banner"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.42f))
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Security key needed",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Security Key Needed",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                    )
                }
            }
            VaultPrimaryButton(
                text = actionLabel,
                icon = Icons.Filled.Lock,
                onClick = onActionClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                minHeight = 44.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("key_locked_restore_button")
            )
        }
    }
}

@Composable
fun VaultScreenLoadingSkeleton(
    cardCount: Int = 3,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "vault_skeleton_pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.68f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "vault_skeleton_alpha"
    )
    val shimmerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulseAlpha)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = VaultSpacing.ScreenHorizontal,
                vertical = VaultSpacing.ScreenVertical
            )
            .testTag("vault_loading_skeleton"),
        verticalArrangement = Arrangement.spacedBy(VaultSpacing.SectionGap)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            LoadingAnimation(
                size = 24.dp,
                contentDescription = "Loading your account"
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Loading your account...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        VaultCard {
            Column(
                modifier = Modifier.padding(VaultSpacing.CardPaddingHero),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .width(96.dp)
                            .height(22.dp)
                            .clip(CircleShape)
                            .background(shimmerColor)
                    )
                    Box(
                        modifier = Modifier
                            .width(78.dp)
                            .height(22.dp)
                            .clip(CircleShape)
                            .background(shimmerColor)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(shimmerColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(shimmerColor)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(VaultSpacing.ButtonMinHeight)
                            .clip(RoundedCornerShape(VaultSpacing.ButtonCornerRadius))
                            .background(shimmerColor)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(VaultSpacing.ButtonMinHeight)
                            .clip(RoundedCornerShape(VaultSpacing.ButtonCornerRadius))
                            .background(shimmerColor)
                    )
                }
            }
        }

        repeat(cardCount) {
            VaultCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(VaultSpacing.CardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(shimmerColor)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.58f)
                                .height(15.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(shimmerColor)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.36f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(shimmerColor)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(68.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmerColor)
                    )
                }
            }
        }
    }
}

@Composable
fun TwoFactorChallengeDialog(
    action: SensitiveAction,
    uid: String,
    totpManager: TotpManager,
    onDismiss: () -> Unit,
    onVerify: (String) -> Boolean
) {
    var code by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val secretStatus = remember(uid) { totpManager.getSecretStatus(uid) }
    val isSecretUnlocked = secretStatus is TotpSecretStatus.Unlocked
    val lockedMessage = when (secretStatus) {
        is TotpSecretStatus.KeyLocked -> secretStatus.reason
        is TotpSecretStatus.InvalidData -> secretStatus.reason
        is TotpSecretStatus.Error -> secretStatus.reason
        TotpSecretStatus.NotProvisioned ->
            "No Two-Factor authenticator key was found on this device. Existing protection remains active."
        is TotpSecretStatus.Unlocked -> null
    }
    var liveCode by remember(uid, isSecretUnlocked) {
        mutableStateOf(if (isSecretUnlocked) totpManager.currentCode(uid) else "")
    }
    var secondsLeft by remember { mutableIntStateOf(totpManager.secondsRemaining()) }

    LaunchedEffect(uid, isSecretUnlocked) {
        if (!isSecretUnlocked) return@LaunchedEffect
        while (true) {
            liveCode = totpManager.currentCode(uid)
            secondsLeft = totpManager.secondsRemaining()
            delay(1000L)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = "Two-Factor Verification",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Security Verification",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Enter your 6-digit verification code to continue:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = VaultTheme.colors.surfaceElevated,
                    border = BorderStroke(1.dp, VaultTheme.colors.borderSubtle)
                ) {
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }

                if (lockedMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = lockedMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Code: ${liveCode.chunked(3).joinToString(" ")}",
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${secondsLeft}s",
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (secondsLeft / 30f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = code,
                    onValueChange = { input ->
                        code = input.filter { it.isDigit() }.take(6)
                        localError = null
                    },
                    label = { Text("6-Digit Code") },
                    placeholder = { Text("000000") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = localError != null,
                    supportingText = localError?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("totp_challenge_input")
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Verify",
                onClick = {
                    val ok = onVerify(code)
                    if (!ok) {
                        localError = "Incorrect code. Please check the 6-digit code and try again."
                    }
                },
                enabled = isSecretUnlocked && code.length == 6,
                minHeight = 44.dp,
                modifier = Modifier.testTag("totp_challenge_confirm_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}

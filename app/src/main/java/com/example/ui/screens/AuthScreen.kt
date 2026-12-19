package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.AuthActionCard
import com.example.ui.components.AuthBrandingSection
import com.example.ui.components.PrivacyAssuranceFooter
import com.example.ui.components.VaultAuthHeroIllustration
import com.example.ui.theme.VaultTheme

/**
 * Illustration-based, Google Sign-In ONLY authentication experience for VaultLedger.
 * Adapts seamlessly between Soft Porcelain Light and Obsidian Dark themes as well as
 * small phones, large phones, landscape orientation, foldables, tablets, and large font scales.
 */
@Composable
fun AuthScreen(
    isSigningIn: Boolean,
    errorMessage: String?,
    infoMessage: String?,
    onContinueWithGoogle: () -> Unit,
    onClearMessages: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val colorScheme = MaterialTheme.colorScheme
    val isDark = vaultColors.isDark

    // Dedicated Porcelain Mist (Light) and Obsidian (Dark) visual tokens
    val pageBackground = if (isDark) colorScheme.background else Color(0xFFF3F7F6)
    val cardSurface = if (isDark) colorScheme.surface else Color(0xFFFFFFFF)
    val cardBorder = if (isDark) vaultColors.borderSubtle else Color(0xFFE1E8E6)
    val primaryText = if (isDark) colorScheme.onBackground else Color(0xFF171C24)
    val secondaryText = if (isDark) colorScheme.onSurfaceVariant else Color(0xFF5D6A75)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(pageBackground)
            .imePadding()
            .testTag("auth_screen")
    ) {
        val availableWidth = maxWidth
        val availableHeight = maxHeight
        val isWideTwoPane = availableWidth >= 680.dp || (availableWidth > availableHeight && availableWidth >= 560.dp)
        val isCompactWidth = availableWidth < 360.dp
        val isShortHeight = availableHeight < 660.dp

        if (isWideTwoPane) {
            // Adaptive Landscape / Foldable / Tablet Two-Pane Layout
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Pane: Rounded Hero Illustration + Branding + Heading
                Column(
                    modifier = Modifier
                        .weight(0.47f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = cardSurface,
                        border = BorderStroke(1.dp, cardBorder),
                        shadowElevation = if (isDark) 0.dp else 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            VaultAuthHeroIllustration(
                                isDark = isDark,
                                pageBackground = cardSurface,
                                primaryEmerald = colorScheme.primary,
                                height = (availableHeight * 0.44f).coerceIn(170.dp, 260.dp),
                                includeBottomArcCutout = true
                            )

                            AuthBrandingSection(
                                centered = false,
                                isCompact = true,
                                primaryColor = colorScheme.primary,
                                primaryText = primaryText,
                                secondaryText = secondaryText,
                                modifier = Modifier.padding(
                                    start = 20.dp,
                                    end = 20.dp,
                                    top = 4.dp,
                                    bottom = 20.dp
                                )
                            )
                        }
                    }
                }

                // Right Pane: Rounded Auth Card + Privacy Footer
                Column(
                    modifier = Modifier
                        .weight(0.53f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {

                        AuthActionCard(
                            isSigningIn = isSigningIn,
                            errorMessage = errorMessage,
                            infoMessage = infoMessage,
                            onContinueWithGoogle = onContinueWithGoogle,
                            onClearMessages = onClearMessages,
                            isDark = isDark,
                            cardSurface = cardSurface,
                            cardBorder = cardBorder,
                            primaryText = primaryText,
                            secondaryText = secondaryText
                        )

                        PrivacyAssuranceFooter(
                            textColor = secondaryText,
                            accentColor = colorScheme.primary
                        )
                    }
                }
            }
        } else {
            // Portrait Mobile Layout (Small, Standard, Large, Tall & Short Displays)
            val heroHeight = when {
                isShortHeight -> 196.dp
                availableHeight > 860.dp -> 264.dp
                else -> 236.dp
            }
            val horizontalPad = if (isCompactWidth) 16.dp else 20.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Full-Bleed Top Hero Illustration
                VaultAuthHeroIllustration(
                    isDark = isDark,
                    pageBackground = pageBackground,
                    primaryEmerald = colorScheme.primary,
                    height = heroHeight + 36.dp,
                    includeBottomArcCutout = true,
                    modifier = Modifier.windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                    )
                )

                // 2. Centered Content Column (Branding -> Auth Card -> Footer)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 500.dp)
                        .padding(horizontal = horizontalPad)
                        .padding(top = if (isShortHeight) 4.dp else 8.dp, bottom = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isShortHeight) 18.dp else 24.dp)
                ) {
                    AuthBrandingSection(
                        centered = true,
                        isCompact = isCompactWidth || isShortHeight,
                        primaryColor = colorScheme.primary,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        modifier = Modifier.fillMaxWidth()
                    )

                    AuthActionCard(
                        isSigningIn = isSigningIn,
                        errorMessage = errorMessage,
                        infoMessage = infoMessage,
                        onContinueWithGoogle = onContinueWithGoogle,
                        onClearMessages = onClearMessages,
                        isDark = isDark,
                        cardSurface = cardSurface,
                        cardBorder = cardBorder,
                        primaryText = primaryText,
                        secondaryText = secondaryText
                    )

                    PrivacyAssuranceFooter(
                        textColor = secondaryText,
                        accentColor = colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

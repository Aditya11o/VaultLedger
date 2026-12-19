package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.animation.SecurityAnimation
import com.example.ui.animation.VaultLottieAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSpacing
import com.example.ui.theme.VaultTheme

/**
 * Biometric app-lock screen displayed before revealing financial records when the user has
 * enabled Biometric App Lock in Vault Security settings.
 */
@Composable
fun BiometricLockScreen(
    displayName: String,
    errorMessage: String?,
    onUnlockClick: () -> Unit,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val metrics = VaultTheme.metrics
    val compactVertical = metrics.isShortHeight

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("biometric_lock_screen"),
        contentAlignment = Alignment.Center
    ) {
        // Subtle ambient emerald halo behind the lock emblem
        Canvas(modifier = Modifier.fillMaxSize()) {
            val haloCenter = Offset(size.width * 0.5f, size.height * 0.28f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.14f), Color.Transparent),
                    center = haloCenter,
                    radius = size.minDimension * 0.55f
                ),
                radius = size.minDimension * 0.55f,
                center = haloCenter
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = metrics.screenHorizontalPadding,
                    vertical = if (compactVertical) 12.dp else 24.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compactVertical) 12.dp else 16.dp)
        ) {
            // Layered Concentric Biometric Emblem (scales down on short/landscape displays)
            Surface(
                modifier = Modifier.size(if (compactVertical) 72.dp else 92.dp),
                shape = RoundedCornerShape(if (compactVertical) 22.dp else 28.dp),
                color = primaryColor.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.22f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Surface(
                        modifier = Modifier.size(if (compactVertical) 54.dp else 68.dp),
                        shape = RoundedCornerShape(if (compactVertical) 16.dp else 20.dp),
                        color = primaryColor.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            SecurityAnimation(
                                asset = VaultLottieAsset.BIOMETRIC_FINGERPRINT,
                                size = if (compactVertical) 44.dp else 56.dp,
                                isPlaying = errorMessage.isNullOrBlank(),
                                tintOverride = primaryColor,
                                contentDescription = "Biometric vault lock"
                            )
                        }
                    }
                }
            }

            SecurityPill(
                label = "Vault Protected",
                icon = Icons.Filled.Lock,
                tint = primaryColor
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "VaultLedger Locked",
                    style = if (compactVertical || metrics.isSmallWidth) {
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.headlineMedium
                    },
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Welcome back, ${displayName.ifBlank { "there" }}. Verify your identity to unlock your private space.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            VaultCard(accentBorder = primaryColor.copy(alpha = 0.28f)) {
                Column(
                    modifier = Modifier.padding(metrics.heroPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VaultLottieAnimation(
                                    asset = VaultLottieAsset.ERROR_ALERT,
                                    size = 22.dp,
                                    tintOverride = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = errorMessage,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("biometric_lock_error")
                                )
                            }
                        }
                    }

                    VaultPrimaryButton(
                        text = "Unlock with Biometrics",
                        icon = Icons.Filled.Fingerprint,
                        minHeight = VaultSpacing.PrimaryCtaMinHeight,
                        onClick = onUnlockClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("biometric_unlock_button")
                    )

                    VaultOutlinedButton(
                        text = "Sign Out",
                        icon = Icons.AutoMirrored.Filled.Logout,
                        onClick = onSignOutClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("biometric_sign_out_button")
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

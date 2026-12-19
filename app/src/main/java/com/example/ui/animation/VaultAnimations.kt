package com.example.ui.animation

import android.content.Context
import android.provider.Settings
import androidx.annotation.RawRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.example.R

/**
 * Centralized registry of bundled offline Lottie JSON assets in `res/raw/`.
 * Every asset is transparent, lightweight (<= 4 KB), and tuned for VaultLedger's
 * Obsidian Dark and Porcelain Light fintech palette.
 */
enum class VaultLottieAsset(
    @RawRes val resId: Int,
    val defaultIterations: Int,
    val defaultSpeed: Float = 1f,
    val reducedMotionProgress: Float = 1f
) {
    SUCCESS_CHECK(
        resId = R.raw.lottie_success_check,
        defaultIterations = 1,
        defaultSpeed = 1.05f,
        reducedMotionProgress = 1f
    ),
    VAULT_SHIELD(
        resId = R.raw.lottie_vault_shield,
        defaultIterations = LottieConstants.IterateForever,
        defaultSpeed = 0.72f,
        reducedMotionProgress = 0.5f
    ),
    BIOMETRIC_FINGERPRINT(
        resId = R.raw.lottie_biometric_fingerprint,
        defaultIterations = LottieConstants.IterateForever,
        defaultSpeed = 0.9f,
        reducedMotionProgress = 0.5f
    ),
    RECEIPT_SCAN(
        resId = R.raw.lottie_receipt_scan,
        defaultIterations = LottieConstants.IterateForever,
        defaultSpeed = 1.0f,
        reducedMotionProgress = 0.5f
    ),
    CLOUD_SYNC(
        resId = R.raw.lottie_cloud_sync,
        defaultIterations = LottieConstants.IterateForever,
        defaultSpeed = 1.0f,
        reducedMotionProgress = 0.25f
    ),
    OFFLINE_STATUS(
        resId = R.raw.lottie_offline_status,
        defaultIterations = LottieConstants.IterateForever,
        defaultSpeed = 0.75f,
        reducedMotionProgress = 0.5f
    ),
    EMPTY_LEDGER(
        resId = R.raw.lottie_empty_ledger,
        defaultIterations = LottieConstants.IterateForever,
        defaultSpeed = 0.65f,
        reducedMotionProgress = 0.0f
    ),
    EMPTY_ANALYTICS(
        resId = R.raw.lottie_empty_analytics,
        defaultIterations = LottieConstants.IterateForever,
        defaultSpeed = 0.65f,
        reducedMotionProgress = 0.5f
    ),
    ERROR_ALERT(
        resId = R.raw.lottie_error_alert,
        defaultIterations = 1,
        defaultSpeed = 1.05f,
        reducedMotionProgress = 1f
    )
}

/**
 * Classifies VaultLedger snackbar/status messages into clean visual feedback states
 * without coupling motion logic to financial ViewModels or repositories.
 */
enum class VaultFeedbackTone {
    SUCCESS,
    ERROR,
    NEUTRAL
}

object VaultMotionClassifier {
    private val errorKeywords = listOf(
        "failed", "error", "unable", "denied", "invalid", "locked",
        "cannot", "couldn't", "incorrect", "mismatch", "not found",
        "blocked", "unavailable", "offline", "cancelled", "canceled",
        "rejected", "declined", "expired", "already", "missing"
    )
    private val successKeywords = listOf(
        "saved", "updated", "logged", "settled", "paid", "confirmed",
        "accepted", "connected", "created", "joined", "backed up",
        "restored", "unlocked", "enabled", "verified", "sent",
        "recorded", "synced", "exported", "copied", "added",
        "claimed", "completed", "cleared", "archived", "deleted", "removed"
    )

    fun classifyMessage(message: String): VaultFeedbackTone {
        val lower = message.lowercase()
        if (errorKeywords.any { lower.contains(it) }) return VaultFeedbackTone.ERROR
        if (successKeywords.any { lower.contains(it) }) return VaultFeedbackTone.SUCCESS
        return VaultFeedbackTone.NEUTRAL
    }

    /**
     * Reads Android's system-wide Animator Duration Scale setting.
     * Returns `true` when the user has disabled animations / enabled reduced motion.
     */
    fun isSystemReducedMotion(context: Context): Boolean {
        return runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Remembers whether reduced motion is enabled in Android accessibility/system settings,
 * refreshing automatically when the host lifecycle resumes.
 */
@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reducedMotion by remember(context) {
        mutableStateOf(VaultMotionClassifier.isSystemReducedMotion(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reducedMotion = VaultMotionClassifier.isSystemReducedMotion(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return reducedMotion
}

/**
 * Tracks whether the current lifecycle owner is active (`ON_START` / `ON_RESUME`) so looping
 * Lottie animations automatically pause when the screen or app moves to the background.
 */
@Composable
fun rememberIsLifecycleActive(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isActive by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isActive = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isActive = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return isActive
}

/**
 * Core reusable, lifecycle-aware, reduced-motion-safe Lottie composable for VaultLedger.
 *
 * - Loads exclusively from bundled offline `res/raw/` JSON compositions.
 * - Automatically pauses when backgrounded.
 * - Renders a crisp static vector keyframe when reduced motion is enabled.
 * - Keeps decorative animations silent to TalkBack (`clearAndSetSemantics`) unless a
 *   meaningful [contentDescription] is explicitly supplied.
 */
@Composable
fun VaultLottieAnimation(
    asset: VaultLottieAsset,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    isPlaying: Boolean = true,
    iterations: Int = asset.defaultIterations,
    speed: Float = asset.defaultSpeed,
    restartOnPlay: Boolean = true,
    tintOverride: Color? = null,
    contentDescription: String? = null,
    onFinished: (() -> Unit)? = null
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val lifecycleActive = rememberIsLifecycleActive()
    val effectivePlaying = isPlaying && lifecycleActive && !reducedMotion

    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(asset.resId))
    val animatedProgress by animateLottieCompositionAsState(
        composition = composition,
        isPlaying = effectivePlaying,
        iterations = iterations,
        speed = speed,
        restartOnPlay = restartOnPlay
    )

    LaunchedEffect(animatedProgress, iterations, effectivePlaying, reducedMotion) {
        if (onFinished != null && iterations == 1 && (reducedMotion || animatedProgress >= 0.99f)) {
            onFinished()
        }
    }

    val dynamicProperties = tintOverride?.let { tint ->
        val argb = tint.toArgb()
        rememberLottieDynamicProperties(
            rememberLottieDynamicProperty(
                property = LottieProperty.STROKE_COLOR,
                value = argb,
                keyPath = arrayOf("**")
            ),
            rememberLottieDynamicProperty(
                property = LottieProperty.COLOR,
                value = argb,
                keyPath = arrayOf("**")
            )
        )
    }

    val a11yModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier.clearAndSetSemantics {}
    }

    Box(
        modifier = modifier
            .size(size)
            .aspectRatio(1f)
            .then(a11yModifier),
        contentAlignment = Alignment.Center
    ) {
        LottieAnimation(
            composition = composition,
            progress = {
                if (reducedMotion) asset.reducedMotionProgress else animatedProgress
            },
            dynamicProperties = dynamicProperties,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size)
        )
    }
}

/**
 * One-shot minimalist emerald checkmark animation for expense saves, settlements,
 * friend connections, backup confirmations, and recurring bill completions.
 */
@Composable
fun SuccessAnimation(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    tintOverride: Color? = null,
    contentDescription: String? = null,
    onFinished: (() -> Unit)? = null
) {
    VaultLottieAnimation(
        asset = VaultLottieAsset.SUCCESS_CHECK,
        modifier = modifier,
        size = size,
        isPlaying = true,
        iterations = 1,
        tintOverride = tintOverride,
        contentDescription = contentDescription,
        onFinished = onFinished
    )
}

/**
 * Subtle, calm empty-state vector illustration for empty transactions, analytics,
 * friends, splits, and lending dashboards.
 */
@Composable
fun EmptyStateAnimation(
    asset: VaultLottieAsset = VaultLottieAsset.EMPTY_LEDGER,
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    tintOverride: Color? = null,
    contentDescription: String? = null
) {
    VaultLottieAnimation(
        asset = asset,
        modifier = modifier,
        size = size,
        isPlaying = true,
        iterations = LottieConstants.IterateForever,
        tintOverride = tintOverride,
        contentDescription = contentDescription
    )
}

/**
 * Smooth looping indicator for cloud sync, reconnecting states, and vault initialization.
 */
@Composable
fun LoadingAnimation(
    asset: VaultLottieAsset = VaultLottieAsset.CLOUD_SYNC,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    tintOverride: Color? = null,
    contentDescription: String? = null
) {
    VaultLottieAnimation(
        asset = asset,
        modifier = modifier,
        size = size,
        isPlaying = true,
        iterations = LottieConstants.IterateForever,
        tintOverride = tintOverride,
        contentDescription = contentDescription
    )
}

/**
 * Purposeful security illustration for E2EE Vault Shield and Biometric Fingerprint states.
 */
@Composable
fun SecurityAnimation(
    asset: VaultLottieAsset = VaultLottieAsset.VAULT_SHIELD,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    isPlaying: Boolean = true,
    tintOverride: Color? = null,
    contentDescription: String? = null
) {
    VaultLottieAnimation(
        asset = asset,
        modifier = modifier,
        size = size,
        isPlaying = isPlaying,
        iterations = asset.defaultIterations,
        tintOverride = tintOverride,
        contentDescription = contentDescription
    )
}

/**
 * Visual states for on-device ML Kit Receipt OCR scanning inside [ExpenseEntryBottomSheet].
 */
enum class ReceiptScanMotionState {
    SCANNING,
    SUCCESS,
    WARNING_OR_ERROR
}

/**
 * Smoothly switches between active receipt OCR laser scanning, one-shot extraction success,
 * and scan warning/error feedback.
 */
@Composable
fun ReceiptScanningAnimation(
    state: ReceiptScanMotionState,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    AnimatedContent(
        targetState = state,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
        label = "receipt_scan_motion_state",
        modifier = modifier
    ) { target ->
        when (target) {
            ReceiptScanMotionState.SCANNING -> VaultLottieAnimation(
                asset = VaultLottieAsset.RECEIPT_SCAN,
                size = size,
                contentDescription = "Scanning receipt on-device"
            )
            ReceiptScanMotionState.SUCCESS -> SuccessAnimation(
                size = size,
                contentDescription = "Receipt extracted successfully"
            )
            ReceiptScanMotionState.WARNING_OR_ERROR -> VaultLottieAnimation(
                asset = VaultLottieAsset.ERROR_ALERT,
                size = size,
                contentDescription = "Receipt scan needs review"
            )
        }
    }
}

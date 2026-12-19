package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.animation.rememberReducedMotionEnabled

/**
 * Custom multi-layered fintech hero illustration for the VaultLedger login screen.
 * Depicts a person interacting with a digital vault & live financial dashboard,
 * flanked by floating encrypted cards, currency tokens, and an emerald security shield,
 * anchored by a soft curved bottom transition into the authentication sheet.
 */
@Composable
fun VaultAuthHeroIllustration(
    isDark: Boolean,
    pageBackground: Color,
    primaryEmerald: Color,
    modifier: Modifier = Modifier,
    height: Dp = 248.dp,
    includeBottomArcCutout: Boolean = true
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val floatTransition = rememberInfiniteTransition(label = "vault_hero_float")
    val primaryFloat by floatTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "primary_float"
    )
    val secondaryFloat by floatTransition.animateFloat(
        initialValue = 1f,
        targetValue = -1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "secondary_float"
    )

    val cardDrift = if (reducedMotion) 0f else primaryFloat
    val coinDrift = if (reducedMotion) 0f else secondaryFloat

    val skyTop = if (isDark) Color(0xFF0D221D) else Color(0xFFD6EFE6)
    val skyMid = if (isDark) Color(0xFF101C24) else Color(0xFFE7F4F0)
    val skyBottom = if (isDark) Color(0xFF0E131A) else Color(0xFFF2F7F6)

    val hillBack = if (isDark) Color(0xFF142A27) else Color(0xFFC5E3DA)
    val hillFront = if (isDark) Color(0xFF102221) else Color(0xFFD7ECE5)
    val cloudFill = if (isDark) Color(0xFF1C2D36).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.72f)
    val sparkleColor = if (isDark) primaryEmerald.copy(alpha = 0.35f) else primaryEmerald.copy(alpha = 0.42f)

    val kioskSurface = if (isDark) Color(0xFF161E28) else Color(0xFFFFFFFF)
    val kioskBorder = if (isDark) Color(0xFF2B3848) else Color(0xFFD5E1DD)
    val kioskInner = if (isDark) Color(0xFF1D2733) else Color(0xFFF4F8F7)
    val cardDark = if (isDark) Color(0xFF1D2836) else Color(0xFF15222E)
    val cardAccent = primaryEmerald
    val coinGold = if (isDark) Color(0xFFF2C15A) else Color(0xFFEAB342)
    val coinRim = if (isDark) Color(0xFFD19B2E) else Color(0xFFC98F1E)

    val skinTone = Color(0xFFE8B496)
    val hairDark = Color(0xFF18222F)
    val jacketTeal = if (isDark) Color(0xFF23A678) else Color(0xFF12805C)
    val jacketHighlight = if (isDark) Color(0xFF39C693) else Color(0xFF1E9B71)
    val trousersSlate = if (isDark) Color(0xFF29384A) else Color(0xFF233242)
    val shoeColor = if (isDark) Color(0xFF0E141C) else Color(0xFF141C25)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clearAndSetSemantics {}
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Soft Atmospheric Sky Backdrop
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to skyTop,
                    0.58f to skyMid,
                    1.0f to skyBottom
                )
            )

            // Subtle emerald aura centered behind the digital vault
            val auraCenter = Offset(w * 0.54f, h * 0.44f)
            val auraRadius = w.coerceAtMost(h * 1.4f) * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryEmerald.copy(alpha = if (isDark) 0.22f else 0.16f),
                        Color.Transparent
                    ),
                    center = auraCenter,
                    radius = auraRadius
                ),
                radius = auraRadius,
                center = auraCenter
            )

            // 2. Soft Clouds (echoing the gentle atmospheric feel of the reference)
            drawSoftCloud(
                center = Offset(w * 0.18f, h * 0.23f),
                scale = w * 0.0011f,
                color = cloudFill
            )
            drawSoftCloud(
                center = Offset(w * 0.84f, h * 0.20f),
                scale = w * 0.00095f,
                color = cloudFill
            )

            // 3. Layered Rolling Hills Silhouette
            val backHillPath = Path().apply {
                moveTo(0f, h * 0.72f)
                cubicTo(
                    w * 0.24f, h * 0.54f,
                    w * 0.46f, h * 0.68f,
                    w * 0.70f, h * 0.57f
                )
                cubicTo(
                    w * 0.84f, h * 0.51f,
                    w * 0.94f, h * 0.60f,
                    w, h * 0.64f
                )
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(backHillPath, color = hillBack)

            val frontHillPath = Path().apply {
                moveTo(0f, h * 0.78f)
                cubicTo(
                    w * 0.28f, h * 0.73f,
                    w * 0.52f, h * 0.66f,
                    w, h * 0.76f
                )
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(frontHillPath, color = hillFront)

            // Subtle dashed orbital encryption trajectory
            val orbitPath = Path().apply {
                moveTo(w * 0.16f, h * 0.62f)
                cubicTo(
                    w * 0.22f, h * 0.30f,
                    w * 0.76f, h * 0.24f,
                    w * 0.86f, h * 0.56f
                )
            }
            drawPath(
                path = orbitPath,
                color = sparkleColor.copy(alpha = 0.45f),
                style = Stroke(
                    width = 1.4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 10f), 0f)
                )
            )

            // Minimalist geometric sparkles & rings
            drawPlusSparkle(Offset(w * 0.24f, h * 0.31f), 4.5.dp.toPx(), sparkleColor)
            drawPlusSparkle(Offset(w * 0.80f, h * 0.36f), 4.dp.toPx(), sparkleColor)
            drawCircle(
                color = sparkleColor,
                radius = 4.dp.toPx(),
                center = Offset(w * 0.75f, h * 0.23f),
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = sparkleColor,
                radius = 2.6.dp.toPx(),
                center = Offset(w * 0.14f, h * 0.44f)
            )

            // Compute proportional hero cluster centered cleanly below the safe-area brand pills
            val sceneUnit = (h * 0.74f).coerceAtMost(w * 0.64f)
            val centerX = w * 0.52f
            val baseGroundY = h * (if (includeBottomArcCutout) 0.89f else 0.93f)

            // 4. Digital Vault & Financial Dashboard Kiosk (Center-Right)
            val dashWidth = sceneUnit * 0.72f
            val dashHeight = sceneUnit * 0.66f
            val dashLeft = centerX - sceneUnit * 0.10f
            val dashTop = baseGroundY - dashHeight - sceneUnit * 0.06f
            val cornerPx = 16.dp.toPx()

            // Pedestal / vault stand shadow
            drawOval(
                color = (if (isDark) Color.Black else Color(0xFF1A3A32)).copy(alpha = 0.14f),
                topLeft = Offset(centerX - sceneUnit * 0.42f, baseGroundY - 6.dp.toPx()),
                size = Size(sceneUnit * 0.98f, 12.dp.toPx())
            )

            // Vault dashboard frame
            drawRoundRect(
                color = kioskSurface,
                topLeft = Offset(dashLeft, dashTop),
                size = Size(dashWidth, dashHeight),
                cornerRadius = CornerRadius(cornerPx, cornerPx)
            )
            drawRoundRect(
                color = kioskBorder,
                topLeft = Offset(dashLeft, dashTop),
                size = Size(dashWidth, dashHeight),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                style = Stroke(width = 1.4.dp.toPx())
            )

            // Inner dashboard header bar
            val pad = dashWidth * 0.10f
            drawCircle(
                color = primaryEmerald,
                radius = 3.dp.toPx(),
                center = Offset(dashLeft + pad + 4.dp.toPx(), dashTop + pad + 4.dp.toPx())
            )
            drawRoundRect(
                color = kioskBorder.copy(alpha = 0.85f),
                topLeft = Offset(dashLeft + pad + 14.dp.toPx(), dashTop + pad + 1.dp.toPx()),
                size = Size(dashWidth * 0.36f, 6.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )

            // Inner chart / vault dial container
            val chartTop = dashTop + dashHeight * 0.25f
            val chartHeight = dashHeight * 0.46f
            val chartWidth = dashWidth - pad * 2f
            drawRoundRect(
                color = kioskInner,
                topLeft = Offset(dashLeft + pad, chartTop),
                size = Size(chartWidth, chartHeight),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )

            // Smooth rising emerald cashflow curve inside dashboard
            val curvePath = Path().apply {
                val cLeft = dashLeft + pad * 1.4f
                val cRight = dashLeft + pad + chartWidth - pad * 0.4f
                val cBottom = chartTop + chartHeight * 0.78f
                val cTop = chartTop + chartHeight * 0.22f
                moveTo(cLeft, cBottom)
                cubicTo(
                    cLeft + (cRight - cLeft) * 0.30f, cBottom - (cBottom - cTop) * 0.10f,
                    cLeft + (cRight - cLeft) * 0.48f, cTop + (cBottom - cTop) * 0.55f,
                    cLeft + (cRight - cLeft) * 0.68f, cTop + (cBottom - cTop) * 0.26f
                )
                cubicTo(
                    cLeft + (cRight - cLeft) * 0.82f, cTop + (cBottom - cTop) * 0.08f,
                    cRight - 10f, cTop + 6f,
                    cRight, cTop
                )
            }
            drawPath(
                path = curvePath,
                color = primaryEmerald,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Circular Digital Vault Dial at top-right corner of the dashboard
            val vaultCenter = Offset(dashLeft + dashWidth - pad * 0.4f, dashTop + dashHeight * 0.16f)
            val vaultR = sceneUnit * 0.125f
            drawCircle(
                color = if (isDark) Color(0xFF0E2B21) else Color(0xFFE1F5EE),
                radius = vaultR * 1.18f,
                center = vaultCenter
            )
            drawCircle(
                color = primaryEmerald,
                radius = vaultR,
                center = vaultCenter
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.28f),
                radius = vaultR * 0.74f,
                center = vaultCenter,
                style = Stroke(width = 1.6.dp.toPx())
            )
            // Lock shackle & body inside vault emblem
            val lockW = vaultR * 0.70f
            val lockH = vaultR * 0.54f
            drawArc(
                color = Color.White,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(vaultCenter.x - lockW * 0.34f, vaultCenter.y - lockH * 0.85f),
                size = Size(lockW * 0.68f, lockH * 0.76f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(vaultCenter.x - lockW * 0.5f, vaultCenter.y - lockH * 0.25f),
                size = Size(lockW, lockH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )

            // Bottom progress bars inside dashboard
            val barY = dashTop + dashHeight * 0.79f
            drawRoundRect(
                color = primaryEmerald.copy(alpha = 0.20f),
                topLeft = Offset(dashLeft + pad, barY),
                size = Size(chartWidth, 6.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            drawRoundRect(
                color = primaryEmerald,
                topLeft = Offset(dashLeft + pad, barY),
                size = Size(chartWidth * 0.68f, 6.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            drawRoundRect(
                color = kioskBorder.copy(alpha = 0.8f),
                topLeft = Offset(dashLeft + pad, barY + 11.dp.toPx()),
                size = Size(chartWidth * 0.45f, 5.dp.toPx()),
                cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
            )

            // 5. Floating Encrypted Payment Card (Upper-Left, gently tilted & floating)
            val floatCardOffset = cardDrift * 4.dp.toPx()
            val cardW = sceneUnit * 0.46f
            val cardH = cardW * 0.62f
            val cardCenter = Offset(dashLeft - cardW * 0.34f, dashTop + dashHeight * 0.14f + floatCardOffset)
            rotate(degrees = -11f, pivot = cardCenter) {
                val cardTL = Offset(cardCenter.x - cardW / 2f, cardCenter.y - cardH / 2f)
                drawRoundRect(
                    color = cardDark,
                    topLeft = cardTL,
                    size = Size(cardW, cardH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                drawRoundRect(
                    color = cardAccent.copy(alpha = 0.45f),
                    topLeft = cardTL,
                    size = Size(cardW, cardH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
                // Gold/Emerald EMV chip
                drawRoundRect(
                    color = coinGold,
                    topLeft = Offset(cardTL.x + cardW * 0.14f, cardTL.y + cardH * 0.28f),
                    size = Size(cardW * 0.18f, cardH * 0.22f),
                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                )
                // Card accent stripe / masked number dots
                drawRoundRect(
                    color = cardAccent,
                    topLeft = Offset(cardTL.x + cardW * 0.14f, cardTL.y + cardH * 0.68f),
                    size = Size(cardW * 0.46f, 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.7f),
                    radius = 4.dp.toPx(),
                    center = Offset(cardTL.x + cardW * 0.80f, cardTL.y + cardH * 0.71f)
                )
            }

            // 6. Floating Currency Tokens (Bottom-Right & Top-Right)
            val coin1Center = Offset(
                dashLeft + dashWidth + sceneUnit * 0.06f,
                dashTop + dashHeight * 0.54f + coinDrift * 3.5.dp.toPx()
            )
            drawCurrencyToken(
                center = coin1Center,
                radius = sceneUnit * 0.082f,
                fill = coinGold,
                rim = coinRim
            )
            val coin2Center = Offset(
                dashLeft - sceneUnit * 0.34f,
                dashTop + dashHeight * 0.44f - coinDrift * 3.dp.toPx()
            )
            drawCurrencyToken(
                center = coin2Center,
                radius = sceneUnit * 0.062f,
                fill = primaryEmerald,
                rim = if (isDark) Color(0xFF1F9A6E) else Color(0xFF0D6E4E)
            )

            // 7. Person Interacting with the Secure Financial Dashboard (Foreground Left)
            val personX = dashLeft - sceneUnit * 0.08f
            val personHeight = sceneUnit * 0.68f
            val headCenter = Offset(personX, baseGroundY - personHeight * 0.87f)
            val headR = personHeight * 0.085f

            // Back leg (trousers + shoe)
            val backLegPath = Path().apply {
                moveTo(personX - personHeight * 0.03f, baseGroundY - personHeight * 0.41f)
                lineTo(personX - personHeight * 0.10f, baseGroundY - personHeight * 0.03f)
                lineTo(personX - personHeight * 0.03f, baseGroundY - personHeight * 0.03f)
                lineTo(personX + personHeight * 0.03f, baseGroundY - personHeight * 0.39f)
                close()
            }
            drawPath(backLegPath, color = trousersSlate.copy(alpha = 0.85f))
            drawRoundRect(
                color = shoeColor,
                topLeft = Offset(personX - personHeight * 0.115f, baseGroundY - personHeight * 0.05f),
                size = Size(personHeight * 0.105f, personHeight * 0.048f),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )

            // Front leg
            val frontLegPath = Path().apply {
                moveTo(personX + personHeight * 0.01f, baseGroundY - personHeight * 0.41f)
                lineTo(personX + personHeight * 0.07f, baseGroundY - personHeight * 0.03f)
                lineTo(personX + personHeight * 0.145f, baseGroundY - personHeight * 0.03f)
                lineTo(personX + personHeight * 0.085f, baseGroundY - personHeight * 0.41f)
                close()
            }
            drawPath(frontLegPath, color = trousersSlate)
            drawRoundRect(
                color = shoeColor,
                topLeft = Offset(personX + personHeight * 0.065f, baseGroundY - personHeight * 0.05f),
                size = Size(personHeight * 0.11f, personHeight * 0.048f),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )

            // Torso (modern teal/emerald sweater jacket)
            val torsoPath = Path().apply {
                moveTo(personX - personHeight * 0.085f, baseGroundY - personHeight * 0.72f)
                cubicTo(
                    personX - personHeight * 0.11f, baseGroundY - personHeight * 0.56f,
                    personX - personHeight * 0.07f, baseGroundY - personHeight * 0.40f,
                    personX - personHeight * 0.05f, baseGroundY - personHeight * 0.39f
                )
                lineTo(personX + personHeight * 0.10f, baseGroundY - personHeight * 0.39f)
                cubicTo(
                    personX + personHeight * 0.115f, baseGroundY - personHeight * 0.52f,
                    personX + personHeight * 0.105f, baseGroundY - personHeight * 0.67f,
                    personX + personHeight * 0.075f, baseGroundY - personHeight * 0.73f
                )
                close()
            }
            drawPath(torsoPath, color = jacketTeal)

            // Raised right arm interacting with the dashboard chart
            val armStart = Offset(personX + personHeight * 0.055f, baseGroundY - personHeight * 0.67f)
            val armElbow = Offset(personX + personHeight * 0.16f, baseGroundY - personHeight * 0.57f)
            val armHand = Offset(dashLeft + pad * 0.9f, chartTop + chartHeight * 0.55f)
            val armPath = Path().apply {
                moveTo(armStart.x, armStart.y)
                quadraticTo(armElbow.x, armElbow.y, armHand.x, armHand.y)
            }
            drawPath(
                path = armPath,
                color = jacketHighlight,
                style = Stroke(width = personHeight * 0.068f, cap = StrokeCap.Round)
            )
            drawCircle(
                color = skinTone,
                radius = personHeight * 0.033f,
                center = armHand
            )
            // Subtle touch ripple on the dashboard screen where user interacts
            drawCircle(
                color = primaryEmerald.copy(alpha = 0.24f),
                radius = 9.dp.toPx(),
                center = armHand
            )

            // Left arm resting cleanly holding a small emerald shield tablet
            val leftHand = Offset(personX - personHeight * 0.04f, baseGroundY - personHeight * 0.49f)
            drawLine(
                color = jacketTeal,
                start = Offset(personX - personHeight * 0.06f, baseGroundY - personHeight * 0.67f),
                end = leftHand,
                strokeWidth = personHeight * 0.062f,
                cap = StrokeCap.Round
            )
            drawRoundRect(
                color = cardDark,
                topLeft = Offset(leftHand.x - 10.dp.toPx(), leftHand.y - 7.dp.toPx()),
                size = Size(16.dp.toPx(), 11.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            drawCircle(
                color = skinTone,
                radius = personHeight * 0.028f,
                center = leftHand
            )

            // Head + Neck + Sleek Hair
            drawLine(
                color = skinTone,
                start = Offset(personX, headCenter.y + headR * 0.6f),
                end = Offset(personX + 1f, baseGroundY - personHeight * 0.72f),
                strokeWidth = headR * 0.75f,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = skinTone,
                radius = headR,
                center = headCenter
            )
            val hairPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = headCenter.x - headR * 1.10f,
                        top = headCenter.y - headR * 1.16f,
                        right = headCenter.x + headR * 0.92f,
                        bottom = headCenter.y - headR * 0.02f,
                        topLeftCornerRadius = CornerRadius(headR * 0.9f, headR * 0.9f),
                        topRightCornerRadius = CornerRadius(headR * 0.8f, headR * 0.8f),
                        bottomLeftCornerRadius = CornerRadius(headR * 0.4f, headR * 0.4f),
                        bottomRightCornerRadius = CornerRadius(headR * 0.2f, headR * 0.2f)
                    )
                )
            }
            drawPath(hairPath, color = hairDark)

            // 8. Soft Curved Bottom Arc Cutout transitioning seamlessly into Page Background
            if (includeBottomArcCutout) {
                val arcDepth = 26.dp.toPx()
                val arcPath = Path().apply {
                    moveTo(0f, h)
                    lineTo(0f, h - arcDepth * 0.35f)
                    quadraticTo(
                        w * 0.50f, h - arcDepth * 1.45f,
                        w, h - arcDepth * 0.35f
                    )
                    lineTo(w, h)
                    close()
                }
                drawPath(arcPath, color = pageBackground)
            }
        }
    }
}

private fun DrawScope.drawSoftCloud(
    center: Offset,
    scale: Float,
    color: Color
) {
    val unit = 44.dp.toPx() * scale.coerceIn(0.45f, 1.35f)
    drawCircle(color = color, radius = unit * 0.44f, center = Offset(center.x - unit * 0.45f, center.y + unit * 0.08f))
    drawCircle(color = color, radius = unit * 0.58f, center = Offset(center.x, center.y - unit * 0.04f))
    drawCircle(color = color, radius = unit * 0.40f, center = Offset(center.x + unit * 0.46f, center.y + unit * 0.10f))
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - unit * 0.86f, center.y + unit * 0.02f),
        size = Size(unit * 1.72f, unit * 0.50f),
        cornerRadius = CornerRadius(unit * 0.25f, unit * 0.25f)
    )
}

private fun DrawScope.drawPlusSparkle(
    center: Offset,
    arm: Float,
    color: Color
) {
    drawLine(
        color = color,
        start = Offset(center.x - arm, center.y),
        end = Offset(center.x + arm, center.y),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = Offset(center.x, center.y - arm),
        end = Offset(center.x, center.y + arm),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawCurrencyToken(
    center: Offset,
    radius: Float,
    fill: Color,
    rim: Color
) {
    drawCircle(color = fill, radius = radius, center = center)
    drawCircle(
        color = rim,
        radius = radius,
        center = center,
        style = Stroke(width = 1.5.dp.toPx())
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.36f),
        radius = radius * 0.66f,
        center = center,
        style = Stroke(width = 1.1.dp.toPx())
    )
    // Minimal currency bars inside token
    val barHalf = radius * 0.28f
    drawLine(
        color = Color.White.copy(alpha = 0.92f),
        start = Offset(center.x, center.y - radius * 0.42f),
        end = Offset(center.x, center.y + radius * 0.42f),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White.copy(alpha = 0.92f),
        start = Offset(center.x - barHalf, center.y - radius * 0.14f),
        end = Offset(center.x + barHalf, center.y - radius * 0.14f),
        strokeWidth = 1.5.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White.copy(alpha = 0.92f),
        start = Offset(center.x - barHalf, center.y + radius * 0.14f),
        end = Offset(center.x + barHalf, center.y + radius * 0.14f),
        strokeWidth = 1.5.dp.toPx(),
        cap = StrokeCap.Round
    )
}

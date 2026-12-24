package com.example.footballpredict.admin.util

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Animated mini-pitch Wi-Fi connection graphic for the Admin app:
 * - While [isConnected] is false, the soccer ball rotates continuously on the penalty spot
 *   while emerald Wi-Fi signal waves pulse toward the goal.
 * - When [isConnected] becomes true, the spinning ball launches along a curved arc with
 *   a glowing emerald-cyan trail into the goal net, triggering a spring net bulge,
 *   celebratory sparkles, and a checkmark badge.
 */
@Composable
fun AdminWifiGoalConnectionAnimation(
    isConnected: Boolean,
    modifier: Modifier = Modifier,
    pitchHeight: Dp = 132.dp,
    showStatusLabel: Boolean = true,
    connectingLabel: String = "Connecting to device...",
    shootingLabel: String = "Device connected!",
    scoredLabel: String = "GOAL! Connected & Transferred"
) {
    val infiniteTransition = rememberInfiniteTransition(label = "admin_wifi_ball_idle")
    val idleSpin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "admin_ball_idle_spin"
    )
    val radarPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "admin_wifi_radar_phase"
    )

    val shotProgress = remember { Animatable(0f) }
    val netRipple = remember { Animatable(0f) }
    val celebrationProgress = remember { Animatable(0f) }
    val badgeScale = remember { Animatable(0f) }

    LaunchedEffect(isConnected) {
        if (isConnected) {
            shotProgress.snapTo(0f)
            netRipple.snapTo(0f)
            celebrationProgress.snapTo(0f)
            badgeScale.snapTo(0f)

            shotProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 560,
                    easing = CubicBezierEasing(0.22f, 0.85f, 0.36f, 1.0f)
                )
            )
            launch {
                netRipple.snapTo(1f)
                netRipple.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.28f,
                        stiffness = 220f
                    )
                )
            }
            launch {
                celebrationProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 680, easing = CubicBezierEasing(0.15f, 0.85f, 0.3f, 1f))
                )
            }
            launch {
                badgeScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        } else {
            shotProgress.snapTo(0f)
            netRipple.snapTo(0f)
            celebrationProgress.snapTo(0f)
            badgeScale.snapTo(0f)
        }
    }

    val isGoalScored = isConnected && shotProgress.value >= 0.97f
    val statusText = when {
        !isConnected -> connectingLabel
        !isGoalScored -> shootingLabel
        else -> scoredLabel
    }
    val statusColor = when {
        isGoalScored -> Color(0xFF10B981)
        isConnected -> Color(0xFF06B6D4)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(pitchHeight)
                .clip(RoundedCornerShape(16.dp))
                .testTag("admin_wifi_goal_animation_canvas")
        ) {
            val w = size.width
            val h = size.height

            drawAdminPitchBackground(w, h)
            drawAdminPitchMarkings(w, h)

            val startPoint = Offset(w * 0.21f, h * 0.54f)
            val controlPoint = Offset(w * 0.56f, h * 0.13f)
            val goalImpactPoint = Offset(w * 0.845f, h * 0.50f)

            val t = shotProgress.value.coerceIn(0f, 1f)
            val ballPos = if (!isConnected) {
                startPoint
            } else {
                adminQuadBezier(startPoint, controlPoint, goalImpactPoint, t)
            }

            val ballRadius = (h * 0.125f).coerceIn(13f, 22f)
            val elevationFactor = if (!isConnected) 0f else sin(t * PI).toFloat().coerceIn(0f, 1f)

            if (!isConnected) {
                drawAdminWifiRadarWaves(
                    origin = startPoint,
                    ballRadius = ballRadius,
                    phase = radarPhase
                )
                drawAdminSpinSwoosh(
                    center = startPoint,
                    radius = ballRadius * 1.48f,
                    rotationDeg = idleSpin
                )
            }

            if (isConnected && t > 0.02f) {
                val trailFade = if (t < 0.92f) 1f else ((1f - t) / 0.08f).coerceIn(0f, 1f)
                if (trailFade > 0.01f) {
                    drawAdminShotTrail(
                        p0 = startPoint,
                        p1 = controlPoint,
                        p2 = goalImpactPoint,
                        currentT = t,
                        ballRadius = ballRadius,
                        alphaMultiplier = trailFade
                    )
                }
            }

            val goalLeftX = w * 0.785f
            val goalRightX = w * 0.925f
            val goalTopY = h * 0.23f
            val goalBottomY = h * 0.77f
            val netBulgePx = netRipple.value * (w * 0.048f)

            drawAdminGoalBackNet(
                leftX = goalLeftX,
                rightX = goalRightX,
                topY = goalTopY,
                bottomY = goalBottomY,
                bulgeX = netBulgePx,
                impactY = goalImpactPoint.y
            )

            val shadowY = if (!isConnected) {
                startPoint.y + ballRadius * 0.92f
            } else {
                startPoint.y + (goalImpactPoint.y - startPoint.y) * t + ballRadius * 0.95f
            }
            val shadowScale = 1f - elevationFactor * 0.35f
            drawOval(
                color = Color.Black.copy(alpha = 0.34f * (1f - elevationFactor * 0.45f)),
                topLeft = Offset(
                    ballPos.x - ballRadius * 0.95f * shadowScale,
                    shadowY - ballRadius * 0.25f * shadowScale
                ),
                size = Size(
                    ballRadius * 1.9f * shadowScale,
                    ballRadius * 0.5f * shadowScale
                )
            )

            val currentRotation = if (!isConnected) {
                idleSpin
            } else {
                idleSpin + t * 540f
            }
            drawAdminSoccerBall(
                center = ballPos,
                radius = ballRadius,
                rotationDeg = currentRotation
            )

            drawAdminGoalFrameFront(
                leftX = goalLeftX,
                rightX = goalRightX,
                topY = goalTopY,
                bottomY = goalBottomY,
                bulgeX = netBulgePx,
                impactY = goalImpactPoint.y,
                isGoalScored = isGoalScored
            )

            if (celebrationProgress.value > 0.01f) {
                drawAdminGoalSparkles(
                    center = Offset(goalLeftX + (goalRightX - goalLeftX) * 0.35f, goalImpactPoint.y),
                    progress = celebrationProgress.value,
                    maxRadius = h * 0.46f
                )
            }

            if (badgeScale.value > 0.02f) {
                drawAdminConnectedBadge(
                    center = Offset(goalRightX - 2f, goalBottomY - 2f),
                    radius = (h * 0.105f).coerceIn(11f, 16f) * badgeScale.value
                )
            }
        }

        if (showStatusLabel && statusText.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isGoalScored) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF10B981),
                        modifier = Modifier.size(16.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("admin_wifi_goal_status_text")
                )
            }
        }
    }
}

private fun adminQuadBezier(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    val x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x
    val y = u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y
    return Offset(x, y)
}

private fun DrawScope.drawAdminPitchBackground(w: Float, h: Float) {
    drawRect(color = Color(0xFF0E3A28), size = Size(w, h))
    val stripeCount = 8
    val stripeW = w / stripeCount
    for (i in 0 until stripeCount) {
        if (i % 2 == 1) {
            drawRect(
                color = Color(0xFF134832),
                topLeft = Offset(i * stripeW, 0f),
                size = Size(stripeW, h)
            )
        }
    }
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF34D399).copy(alpha = 0.14f),
                Color.Transparent,
                Color.Black.copy(alpha = 0.25f)
            ),
            center = Offset(w * 0.5f, h * 0.18f),
            radius = w * 0.85f
        ),
        size = Size(w, h)
    )
}

private fun DrawScope.drawAdminPitchMarkings(w: Float, h: Float) {
    val lineColor = Color.White.copy(alpha = 0.24f)
    val stroke = Stroke(width = 2.2f)
    val padX = w * 0.055f
    val padY = h * 0.085f

    drawRoundRect(
        color = lineColor,
        topLeft = Offset(padX, padY),
        size = Size(w - padX * 2f - w * 0.08f, h - padY * 2f),
        cornerRadius = CornerRadius(4f, 4f),
        style = stroke
    )

    val boxW = w * 0.23f
    val boxTop = h * 0.22f
    val boxH = h * 0.56f
    drawRect(
        color = lineColor,
        topLeft = Offset(padX, boxTop),
        size = Size(boxW, boxH),
        style = stroke
    )

    drawRect(
        color = lineColor,
        topLeft = Offset(padX, h * 0.35f),
        size = Size(w * 0.09f, h * 0.30f),
        style = stroke
    )

    drawCircle(
        color = lineColor.copy(alpha = 0.45f),
        radius = 3.2f,
        center = Offset(w * 0.21f, h * 0.54f)
    )

    drawArc(
        color = lineColor,
        startAngle = -54f,
        sweepAngle = 108f,
        useCenter = false,
        topLeft = Offset(padX + boxW - h * 0.15f, h * 0.34f),
        size = Size(h * 0.30f, h * 0.32f),
        style = stroke
    )

    val centerX = w * 0.50f
    drawLine(
        color = lineColor.copy(alpha = 0.18f),
        start = Offset(centerX, padY),
        end = Offset(centerX, h - padY),
        strokeWidth = 2f
    )
    drawCircle(
        color = lineColor.copy(alpha = 0.18f),
        radius = h * 0.16f,
        center = Offset(centerX, h * 0.50f),
        style = stroke
    )
}

private fun DrawScope.drawAdminWifiRadarWaves(
    origin: Offset,
    ballRadius: Float,
    phase: Float
) {
    val waveCount = 3
    for (i in 0 until waveCount) {
        val p = (phase + i / waveCount.toFloat()) % 1f
        val waveRadius = ballRadius * (1.5f + p * 3.1f)
        val alpha = ((1f - p) * (1f - p) * 0.85f).coerceIn(0f, 0.85f)
        val strokeW = (5.2f * (1f - p * 0.45f)).coerceAtLeast(2.0f)
        drawArc(
            color = Color(0xFF34D399).copy(alpha = alpha),
            startAngle = -38f,
            sweepAngle = 76f,
            useCenter = false,
            topLeft = Offset(origin.x - waveRadius, origin.y - waveRadius),
            size = Size(waveRadius * 2f, waveRadius * 2f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawAdminSpinSwoosh(
    center: Offset,
    radius: Float,
    rotationDeg: Float
) {
    rotate(degrees = rotationDeg, pivot = center) {
        val arcSize = Size(radius * 2f, radius * 2f)
        val topLeft = Offset(center.x - radius, center.y - radius)
        drawArc(
            color = Color.White.copy(alpha = 0.52f),
            startAngle = -140f,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = 2.4f, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color(0xFF6EE7B7).copy(alpha = 0.45f),
            startAngle = 40f,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = 2.4f, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawAdminShotTrail(
    p0: Offset,
    p1: Offset,
    p2: Offset,
    currentT: Float,
    ballRadius: Float,
    alphaMultiplier: Float
) {
    val segments = 22
    val trailLength = 0.34f
    val startT = (currentT - trailLength).coerceAtLeast(0f)
    for (i in 0 until segments) {
        val frac0 = i / segments.toFloat()
        val frac1 = (i + 1) / segments.toFloat()
        val t0 = startT + (currentT - startT) * frac0
        val t1 = startT + (currentT - startT) * frac1
        val pt0 = adminQuadBezier(p0, p1, p2, t0)
        val pt1 = adminQuadBezier(p0, p1, p2, t1)

        val progressInTrail = frac1
        val width = (ballRadius * 1.15f * progressInTrail).coerceAtLeast(2f)
        val alpha = (progressInTrail * progressInTrail * 0.72f * alphaMultiplier).coerceIn(0f, 0.72f)
        val color = if (progressInTrail > 0.6f) {
            Color(0xFF67E8F9).copy(alpha = alpha)
        } else {
            Color(0xFF34D399).copy(alpha = alpha)
        }
        drawLine(
            color = color,
            start = pt0,
            end = pt1,
            strokeWidth = width,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawAdminGoalBackNet(
    leftX: Float,
    rightX: Float,
    topY: Float,
    bottomY: Float,
    bulgeX: Float,
    impactY: Float
) {
    val backTopX = rightX - (rightX - leftX) * 0.14f
    val backBottomX = rightX
    val midCtrlX = rightX + bulgeX * 1.35f

    val interior = Path().apply {
        moveTo(leftX, topY)
        lineTo(backTopX, topY + 6f)
        quadraticTo(midCtrlX, impactY, backBottomX, bottomY - 4f)
        lineTo(leftX, bottomY)
        close()
    }
    drawPath(path = interior, color = Color.White.copy(alpha = 0.08f))

    val rows = 9
    for (r in 1 until rows) {
        val frac = r / rows.toFloat()
        val yLeft = topY + (bottomY - topY) * frac
        val yRight = (topY + 6f) + ((bottomY - 4f) - (topY + 6f)) * frac
        val distFromImpact = abs(yRight - impactY) / ((bottomY - topY) * 0.55f)
        val localBulge = bulgeX * (1f - distFromImpact.coerceIn(0f, 1f))
        val endX = backTopX + (backBottomX - backTopX) * frac + localBulge
        drawLine(
            color = Color.White.copy(alpha = 0.34f),
            start = Offset(leftX, yLeft),
            end = Offset(endX, yRight),
            strokeWidth = 1.4f
        )
    }

    val cols = 5
    for (c in 1..cols) {
        val frac = c / cols.toFloat()
        val topX = leftX + (backTopX - leftX) * frac
        val bottomX = leftX + (backBottomX - leftX) * frac
        val curveCtrlX = (topX + bottomX) * 0.5f + bulgeX * frac * 1.25f
        val path = Path().apply {
            moveTo(topX, topY + 6f * frac)
            quadraticTo(curveCtrlX, impactY, bottomX, bottomY - 4f * frac)
        }
        drawPath(
            path = path,
            color = Color.White.copy(alpha = 0.36f),
            style = Stroke(width = 1.4f)
        )
    }
}

private fun DrawScope.drawAdminGoalFrameFront(
    leftX: Float,
    rightX: Float,
    topY: Float,
    bottomY: Float,
    bulgeX: Float,
    impactY: Float,
    isGoalScored: Boolean
) {
    val backTopX = rightX - (rightX - leftX) * 0.14f
    val backBottomX = rightX
    val frameColor = if (isGoalScored) Color(0xFFECFDF5) else Color.White

    val netOutline = Path().apply {
        moveTo(leftX, topY)
        lineTo(backTopX, topY + 6f)
        quadraticTo(rightX + bulgeX * 1.35f, impactY, backBottomX, bottomY - 4f)
        lineTo(leftX, bottomY)
    }
    drawPath(
        path = netOutline,
        color = frameColor.copy(alpha = 0.78f),
        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    drawLine(
        color = frameColor,
        start = Offset(leftX, topY),
        end = Offset(leftX, bottomY),
        strokeWidth = 5.2f,
        cap = StrokeCap.Round
    )
    drawCircle(color = frameColor, radius = 3.2f, center = Offset(leftX, topY))
    drawCircle(color = frameColor, radius = 3.2f, center = Offset(leftX, bottomY))
}

private fun DrawScope.drawAdminSoccerBall(
    center: Offset,
    radius: Float,
    rotationDeg: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF6EE7B7).copy(alpha = 0.25f),
                Color.Transparent
            ),
            center = center,
            radius = radius * 1.45f
        ),
        radius = radius * 1.45f,
        center = center
    )

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFFFFF),
                Color(0xFFF1F5F9),
                Color(0xFFCBD5E1)
            ),
            center = Offset(center.x - radius * 0.25f, center.y - radius * 0.25f),
            radius = radius * 1.25f
        ),
        radius = radius,
        center = center
    )

    rotate(degrees = rotationDeg, pivot = center) {
        val patchColor = Color(0xFF1E293B)
        val seamColor = Color(0xFF475569).copy(alpha = 0.65f)

        val centerPent = Path()
        val pentRadius = radius * 0.38f
        for (i in 0 until 5) {
            val angle = (-90.0 + i * 72.0) * PI / 180.0
            val px = center.x + (cos(angle) * pentRadius).toFloat()
            val py = center.y + (sin(angle) * pentRadius).toFloat()
            if (i == 0) centerPent.moveTo(px, py) else centerPent.lineTo(px, py)

            val rimX = center.x + (cos(angle) * radius * 0.84f).toFloat()
            val rimY = center.y + (sin(angle) * radius * 0.84f).toFloat()
            drawLine(
                color = seamColor,
                start = Offset(px, py),
                end = Offset(rimX, rimY),
                strokeWidth = 1.5f
            )

            val patchCenter = Offset(
                center.x + (cos(angle) * radius * 0.88f).toFloat(),
                center.y + (sin(angle) * radius * 0.88f).toFloat()
            )
            val rimPatch = Path()
            val rimR = radius * 0.26f
            for (k in 0 until 5) {
                val a2 = angle + (k * 72.0) * PI / 180.0
                val rx = patchCenter.x + (cos(a2) * rimR).toFloat()
                val ry = patchCenter.y + (sin(a2) * rimR).toFloat()
                if (k == 0) rimPatch.moveTo(rx, ry) else rimPatch.lineTo(rx, ry)
            }
            rimPatch.close()
            drawPath(path = rimPatch, color = patchColor)
        }
        centerPent.close()
        drawPath(path = centerPent, color = patchColor)
    }

    drawCircle(
        color = Color(0xFF0F172A).copy(alpha = 0.72f),
        radius = radius,
        center = center,
        style = Stroke(width = 1.9f)
    )
}

private fun DrawScope.drawAdminGoalSparkles(
    center: Offset,
    progress: Float,
    maxRadius: Float
) {
    val alpha = (1f - progress * 0.85f).coerceIn(0f, 1f)
    val angles = listOf(-150f, -120f, -80f, -40f, 15f, 55f, 110f, 155f)
    angles.forEachIndexed { idx, deg ->
        val rad = deg * PI / 180.0
        val dist = maxRadius * (0.28f + progress * (0.68f + (idx % 3) * 0.12f))
        val pos = Offset(
            center.x + (cos(rad) * dist).toFloat(),
            center.y + (sin(rad) * dist).toFloat()
        )
        val color = if (idx % 2 == 0) Color(0xFF34D399) else Color(0xFFFBBF24)
        if (idx % 3 == 0) {
            val starR = (7.2f * (1f - progress * 0.35f)).coerceAtLeast(3f)
            val star = Path().apply {
                moveTo(pos.x, pos.y - starR)
                lineTo(pos.x + starR * 0.32f, pos.y - starR * 0.32f)
                lineTo(pos.x + starR, pos.y)
                lineTo(pos.x + starR * 0.32f, pos.y + starR * 0.32f)
                lineTo(pos.x, pos.y + starR)
                lineTo(pos.x - starR * 0.32f, pos.y + starR * 0.32f)
                lineTo(pos.x - starR, pos.y)
                lineTo(pos.x - starR * 0.32f, pos.y - starR * 0.32f)
                close()
            }
            drawPath(path = star, color = color.copy(alpha = alpha))
        } else {
            val tailDist = (dist - 12f).coerceAtLeast(0f)
            val tail = Offset(
                center.x + (cos(rad) * tailDist).toFloat(),
                center.y + (sin(rad) * tailDist).toFloat()
            )
            drawLine(
                color = color.copy(alpha = alpha),
                start = tail,
                end = pos,
                strokeWidth = 3.0f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawAdminConnectedBadge(
    center: Offset,
    radius: Float
) {
    drawCircle(color = Color(0xFF064E3B), radius = radius + 2.5f, center = center)
    drawCircle(color = Color(0xFF10B981), radius = radius, center = center)

    val checkPath = Path().apply {
        moveTo(center.x - radius * 0.42f, center.y + radius * 0.02f)
        lineTo(center.x - radius * 0.10f, center.y + radius * 0.34f)
        lineTo(center.x + radius * 0.44f, center.y - radius * 0.28f)
    }
    drawPath(
        path = checkPath,
        color = Color.White,
        style = Stroke(width = 3.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

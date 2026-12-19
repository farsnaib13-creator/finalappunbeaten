package com.example.footballpredict.ui.standings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.footballpredict.R
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

private data class ConfettiSpec(
    val xFraction: Float,
    val driftPx: Float,
    val fallFraction: Float,
    val widthDp: Float,
    val heightDp: Float,
    val phaseOffset: Float,
    val spinDegrees: Float,
    val colorIndex: Int
)

private val CONFETTI_SPECS = List(26) { i ->
    val norm = (i + 0.5f) / 26f
    ConfettiSpec(
        xFraction = (0.06f + norm * 0.88f).coerceIn(0.05f, 0.95f),
        driftPx = ((i % 5) - 2) * 14f,
        fallFraction = 0.62f + (i % 4) * 0.11f,
        widthDp = if (i % 3 == 0) 6.5f else 5f,
        heightDp = if (i % 2 == 0) 10f else 6.5f,
        phaseOffset = (i % 6) * 0.045f,
        spinDegrees = if (i % 2 == 0) 240f else -210f,
        colorIndex = i % 5
    )
}

@Composable
fun TopThreeCelebrationOverlay(
    celebration: TopThreeCelebration?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val confettiProgress = remember { Animatable(0f) }

    LaunchedEffect(celebration?.triggerId) {
        if (celebration != null) {
            confettiProgress.snapTo(0f)
            confettiProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 2200, easing = LinearEasing)
            )
            delay(1400L)
            onDismiss()
        }
    }

    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val rankAccent = when (celebration?.rank) {
        1 -> if (isDarkSurface) Color(0xFFFACC15) else Color(0xFFD97706)
        2 -> if (isDarkSurface) Color(0xFFCBD5E1) else Color(0xFF475569)
        else -> if (isDarkSurface) Color(0xFFFB923C) else Color(0xFFB45309)
    }
    val confettiPalette = remember(rankAccent) {
        listOf(
            rankAccent,
            Color(0xFF10B981),
            Color(0xFF38BDF8),
            Color(0xFFF43F5E),
            Color(0xFFA855F7)
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        if (celebration != null && confettiProgress.value < 1f) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .height(190.dp)
            ) {
                val p = confettiProgress.value
                val w = size.width
                val h = size.height
                CONFETTI_SPECS.forEach { spec ->
                    val localT = ((p - spec.phaseOffset) / (1f - spec.phaseOffset)).coerceIn(0f, 1f)
                    if (localT > 0f) {
                        val fadeInAlpha = (localT / 0.14f).coerceIn(0f, 1f)
                        val fadeOutAlpha = ((1f - localT) / 0.28f).coerceIn(0f, 1f)
                        val alpha = (fadeInAlpha * fadeOutAlpha).coerceIn(0f, 1f) * 0.9f
                        if (alpha > 0.02f) {
                            val sway = sin(localT * 2.0 * PI + spec.phaseOffset * 12.0).toFloat() * 10.dp.toPx()
                            val x = w * spec.xFraction + spec.driftPx * localT + sway
                            val y = -8.dp.toPx() + (h * spec.fallFraction) * (localT * (0.45f + 0.55f * localT))
                            val rectW = spec.widthDp.dp.toPx()
                            val rectH = spec.heightDp.dp.toPx()
                            val color = confettiPalette[spec.colorIndex].copy(alpha = alpha)
                            rotate(degrees = spec.spinDegrees * localT, pivot = Offset(x, y)) {
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(x - rectW / 2f, y - rectH / 2f),
                                    size = Size(rectW, rectH),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = celebration != null,
            enter = fadeIn(tween(220)) +
                slideInVertically(tween(280, easing = FastOutSlowInEasing)) { -it / 2 } +
                scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.94f),
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it / 2 }
        ) {
            celebration?.let { info ->
                val title = when (info.rank) {
                    1 -> stringResource(R.string.celebration_rank_1_title)
                    2 -> stringResource(R.string.celebration_rank_2_title)
                    else -> stringResource(R.string.celebration_rank_3_title)
                }
                val subtitle = stringResource(R.string.celebration_pts_format, info.username, info.points)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .testTag("standings_top3_celebration_banner"),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.5.dp, rankAccent.copy(alpha = 0.7f)),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = rankAccent.copy(alpha = 0.16f),
                            shape = CircleShape,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.EmojiEvents,
                                    contentDescription = stringResource(R.string.celebration_trophy_desc),
                                    tint = rankAccent,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (info.prizeText.isNotBlank()) {
                                    Surface(
                                        color = rankAccent.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = info.prizeText,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = rankAccent,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("standings_top3_celebration_dismiss")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.celebration_dismiss_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

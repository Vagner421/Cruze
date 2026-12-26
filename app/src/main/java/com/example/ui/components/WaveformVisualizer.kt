package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.example.theme.LocalCruzeTokens
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val BASE_WAVE_WEIGHTS = floatArrayOf(
    0.08f, 0.10f, 0.12f, 0.15f, 0.14f, 0.20f, 0.28f, 0.22f,
    0.16f, 0.24f, 0.36f, 0.48f, 0.32f, 0.26f, 0.56f, 0.72f,
    0.96f, 0.74f, 0.44f, 0.62f, 0.42f, 0.28f, 0.22f, 0.32f,
    0.26f, 0.18f, 0.14f, 0.18f, 0.14f, 0.11f, 0.09f, 0.08f
)

@Composable
fun WaveformVisualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 26.dp
) {
    if (isPlaying) {
        AnimatedWaveformBars(modifier = modifier, height = height)
    } else {
        StaticWaveformBars(modifier = modifier, height = height)
    }
}

@Composable
private fun AnimatedWaveformBars(
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp
) {
    val tokens = LocalCruzeTokens.current
    val transition = rememberInfiniteTransition(label = "audio_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val count = BASE_WAVE_WEIGHTS.size
        val step = size.width / count
        val barWidth = (step * 0.42f).coerceAtLeast(1.8.dp.toPx())
        val midY = size.height / 2f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (i in 0 until count) {
            val base = BASE_WAVE_WEIGHTS[i]
            val modulation = 0.55f + 0.45f * abs(sin(phase + i * 0.55f))
            val barH = (size.height * base * modulation).coerceAtLeast(2.2.dp.toPx())
            val centerRatio = 1f - abs((i - count / 2f) / (count / 2f))
            val color = if (centerRatio > 0.35f) {
                tokens.textPrimary.copy(alpha = 0.85f)
            } else {
                tokens.textSecondary.copy(alpha = 0.38f + centerRatio * 0.32f)
            }

            drawRoundRect(
                color = color,
                topLeft = Offset(x = i * step + (step - barWidth) / 2f, y = midY - barH / 2f),
                size = Size(width = barWidth, height = barH),
                cornerRadius = corner
            )
        }
    }
}

@Composable
private fun StaticWaveformBars(
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp
) {
    val tokens = LocalCruzeTokens.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val count = BASE_WAVE_WEIGHTS.size
        val step = size.width / count
        val barWidth = (step * 0.42f).coerceAtLeast(1.8.dp.toPx())
        val midY = size.height / 2f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (i in 0 until count) {
            val base = BASE_WAVE_WEIGHTS[i]
            val barH = (size.height * base * 0.78f).coerceAtLeast(2.2.dp.toPx())
            val centerRatio = 1f - abs((i - count / 2f) / (count / 2f))
            val color = tokens.textSecondary.copy(alpha = 0.38f + centerRatio * 0.32f)

            drawRoundRect(
                color = color,
                topLeft = Offset(x = i * step + (step - barWidth) / 2f, y = midY - barH / 2f),
                size = Size(width = barWidth, height = barH),
                cornerRadius = corner
            )
        }
    }
}

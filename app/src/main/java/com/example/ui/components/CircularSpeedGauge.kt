package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.SpeedDataOrigin
import com.example.models.SpeedUnit
import com.example.theme.LocalCruzeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val GAUGE_START_ANGLE = 135f
private const val GAUGE_SWEEP_TOTAL = 270f
private const val GAUGE_TOTAL_TICKS = 72
private val GAUGE_TICK_COS = FloatArray(GAUGE_TOTAL_TICKS + 1) { i ->
    val rad = (GAUGE_START_ANGLE + GAUGE_SWEEP_TOTAL * (i / GAUGE_TOTAL_TICKS.toFloat())) * (PI / 180.0)
    cos(rad).toFloat()
}
private val GAUGE_TICK_SIN = FloatArray(GAUGE_TOTAL_TICKS + 1) { i ->
    val rad = (GAUGE_START_ANGLE + GAUGE_SWEEP_TOTAL * (i / GAUGE_TOTAL_TICKS.toFloat())) * (PI / 180.0)
    sin(rad).toFloat()
}

@Composable
fun CircularSpeedGauge(
    speedKmh: Float?,
    speedUnit: SpeedUnit,
    speedOrigin: SpeedDataOrigin,
    modifier: Modifier = Modifier,
    valueFontSize: TextUnit = 52.sp
) {
    val tokens = LocalCruzeTokens.current
    val maxGaugeSpeed = if (speedUnit == SpeedUnit.MPH) 140f else 220f
    val convertedSpeed = speedKmh?.let { kmh ->
        if (speedUnit == SpeedUnit.MPH) kmh * 0.621371f else kmh
    }
    val targetFraction = if (convertedSpeed != null) {
        (convertedSpeed / maxGaugeSpeed).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 320),
        label = "speed_arc"
    )

    Box(
        modifier = modifier.aspectRatio(1f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val diameter = size.minDimension
            val center = Offset(size.width / 2f, size.height / 2f)
            val startAngle = 135f
            val sweepTotal = 270f

            val outerRingRadius = diameter * 0.45f
            val outerStroke = diameter * 0.058f
            val tickOuterRadius = outerRingRadius - outerStroke * 0.72f
            val tickInnerMinor = tickOuterRadius - diameter * 0.036f
            val tickInnerMajor = tickOuterRadius - diameter * 0.062f

            // Anel externo sutil
            drawArc(
                color = tokens.border.copy(alpha = 0.45f),
                startAngle = startAngle,
                sweepAngle = sweepTotal,
                useCenter = false,
                topLeft = Offset(center.x - outerRingRadius - outerStroke * 0.65f, center.y - outerRingRadius - outerStroke * 0.65f),
                size = Size((outerRingRadius + outerStroke * 0.65f) * 2f, (outerRingRadius + outerStroke * 0.65f) * 2f),
                style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
            )

            // Trilha principal do arco
            drawArc(
                color = tokens.surfaceElevated.copy(alpha = 0.85f),
                startAngle = startAngle,
                sweepAngle = sweepTotal,
                useCenter = false,
                topLeft = Offset(center.x - outerRingRadius, center.y - outerRingRadius),
                size = Size(outerRingRadius * 2f, outerRingRadius * 2f),
                style = Stroke(width = outerStroke, cap = StrokeCap.Butt)
            )

            // Marcações radiais finas ao redor do mostrador (vetores pré-calculados)
            val majorStrokePx = 2.dp.toPx()
            val minorStrokePx = 1.dp.toPx()
            for (i in 0..GAUGE_TOTAL_TICKS) {
                val frac = i / GAUGE_TOTAL_TICKS.toFloat()
                val isMajor = i % 9 == 0
                val rStart = if (isMajor) tickInnerMajor else tickInnerMinor
                val isLit = convertedSpeed != null && frac <= animatedFraction
                val cosA = GAUGE_TICK_COS[i]
                val sinA = GAUGE_TICK_SIN[i]

                drawLine(
                    color = when {
                        isLit -> tokens.accentBright.copy(alpha = if (isMajor) 0.95f else 0.65f)
                        isMajor -> tokens.textSecondary.copy(alpha = 0.6f)
                        else -> tokens.textMuted.copy(alpha = 0.45f)
                    },
                    start = Offset(
                        x = center.x + rStart * cosA,
                        y = center.y + rStart * sinA
                    ),
                    end = Offset(
                        x = center.x + tickOuterRadius * cosA,
                        y = center.y + tickOuterRadius * sinA
                    ),
                    strokeWidth = if (isMajor) majorStrokePx else minorStrokePx
                )
            }

            // Arco iluminado em azul-gelo conforme velocidade real
            if (convertedSpeed != null && animatedFraction > 0.005f) {
                val activeSweep = sweepTotal * animatedFraction
                // Halo difuso
                drawArc(
                    color = tokens.accent.copy(alpha = 0.24f),
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = Offset(center.x - outerRingRadius, center.y - outerRingRadius),
                    size = Size(outerRingRadius * 2f, outerRingRadius * 2f),
                    style = Stroke(width = outerStroke * 1.9f, cap = StrokeCap.Butt)
                )
                // Arco principal brilhante
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to tokens.accent.copy(alpha = 0.45f),
                        0.65f to tokens.accent,
                        1.0f to tokens.accentBright,
                        center = center
                    ),
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = Offset(center.x - outerRingRadius, center.y - outerRingRadius),
                    size = Size(outerRingRadius * 2f, outerRingRadius * 2f),
                    style = Stroke(width = outerStroke, cap = StrokeCap.Butt)
                )

                // Ponteiro luminoso radial na ponta do arco
                val tipRad = (startAngle + activeSweep) * (PI / 180.0)
                val tipInner = tickInnerMajor * 0.92f
                val tipOuter = outerRingRadius + outerStroke * 0.72f
                drawLine(
                    color = Color.White.copy(alpha = 0.92f),
                    start = Offset(
                        x = center.x + (tipInner * cos(tipRad)).toFloat(),
                        y = center.y + (tipInner * sin(tipRad)).toFloat()
                    ),
                    end = Offset(
                        x = center.x + (tipOuter * cos(tipRad)).toFloat(),
                        y = center.y + (tipOuter * sin(tipRad)).toFloat()
                    ),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(top = 6.dp)
        ) {
            if (convertedSpeed != null) {
                Text(
                    text = convertedSpeed.toInt().toString(),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = valueFontSize,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = valueFontSize,
                        fontFeatureSettings = "tnum"
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1
                )
                Text(
                    text = speedUnit.suffix,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = tokens.textSecondary
                )
                if (speedOrigin == SpeedDataOrigin.GPS) {
                    Text(
                        text = "GPS",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = tokens.accentBright
                    )
                }
            } else {
                Text(
                    text = "--",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = valueFontSize,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = valueFontSize,
                        fontFeatureSettings = "tnum"
                    ),
                    color = tokens.textSecondary.copy(alpha = 0.72f),
                    maxLines = 1
                )
                Text(
                    text = speedUnit.suffix,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = tokens.textMuted
                )
            }
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.theme.LocalCruzeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Arco fino minimalista para RPM do motor, sem barra grossa segmentada e sem velocímetro circular gigante.
 */
@Composable
fun RpmMicroGauge(
    rpmValue: Float?,
    maxRpm: Float = 7000f,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val ratio = if (rpmValue != null) (rpmValue / maxRpm).coerceIn(0f, 1f) else 0f
    val isHighRpm = rpmValue != null && rpmValue >= 5500f
    val activeColor = when {
        rpmValue == null -> tokens.textMuted
        isHighRpm -> tokens.warning
        else -> tokens.accentBright
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        val w = size.width
        val h = size.height
        val radius = w * 0.92f
        val centerX = w / 2f
        val centerY = h + radius - 6.dp.toPx()

        val startAngle = 248f
        val sweepTotal = 44f
        val topLeft = Offset(centerX - radius, centerY - radius)
        val arcSize = Size(radius * 2f, radius * 2f)

        // Trilha fina
        drawArc(
            color = tokens.border,
            startAngle = startAngle,
            sweepAngle = sweepTotal,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        )

        // Poucos marcadores discretos ao longo do arco
        val tickCount = 5
        for (i in 0 until tickCount) {
            val frac = i / (tickCount - 1f)
            val angleRad = (startAngle + sweepTotal * frac) * (PI / 180.0)
            val innerR = radius + 2.dp.toPx()
            val outerR = radius + 6.dp.toPx()
            drawLine(
                color = tokens.textMuted,
                start = Offset(
                    x = centerX + (innerR * cos(angleRad)).toFloat(),
                    y = centerY + (innerR * sin(angleRad)).toFloat()
                ),
                end = Offset(
                    x = centerX + (outerR * cos(angleRad)).toFloat(),
                    y = centerY + (outerR * sin(angleRad)).toFloat()
                ),
                strokeWidth = 1.dp.toPx()
            )
        }

        if (rpmValue != null && ratio > 0f) {
            val activeSweep = sweepTotal * ratio
            drawArc(
                color = activeColor,
                startAngle = startAngle,
                sweepAngle = activeSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
            )

            // Pequeno indicador verde na ponta do arco
            val tipRad = (startAngle + activeSweep) * (PI / 180.0)
            val tipOffset = Offset(
                x = centerX + (radius * cos(tipRad)).toFloat(),
                y = centerY + (radius * sin(tipRad)).toFloat()
            )
            drawCircle(
                color = activeColor.copy(alpha = 0.35f),
                radius = 5.5.dp.toPx(),
                center = tipOffset
            )
            drawCircle(
                color = activeColor,
                radius = 3.dp.toPx(),
                center = tipOffset
            )
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.TelemetrySnapshot
import com.example.theme.LocalCruzeTokens
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TopStatusBar(
    telemetry: TelemetrySnapshot = TelemetrySnapshot(),
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(10_000L)
        }
    }

    val localePtBr = remember { Locale("pt", "BR") }
    val dateFormat = remember(localePtBr) { SimpleDateFormat("d MMM", localePtBr) }
    val timeFormat = remember(localePtBr) { SimpleDateFormat("HH:mm", localePtBr) }

    val formattedDate = remember(nowMs / 60_000L) {
        dateFormat.format(Date(nowMs))
            .replace(".", "")
            .uppercase(localePtBr)
    }
    val formattedTime = remember(nowMs / 10_000L) {
        timeFormat.format(Date(nowMs))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("top_status_bar")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(53.dp)
                .padding(horizontal = 28.dp)
        ) {
            // Esquerda: Temperatura ambiente real (OBD-II PID 0x46) ou traço limpo "-- °C"
            val ambientText = telemetry.ambientAirTempCelsius?.let { "$it °C" } ?: "-- °C"
            Text(
                text = ambientText,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                ),
                color = if (telemetry.ambientAirTempCelsius != null) tokens.textPrimary else tokens.textSecondary,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .testTag("top_bar_ambient_temp")
            )

            // Centro: CRUZE com peso médio e espaçamento amplo premium
            Text(
                text = stringResource(R.string.top_brand_wordmark),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 10.sp
                ),
                color = tokens.textPrimary,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("top_bar_brand")
            )

            // Direita: Data curta OEM (ex: 17 DEZ) + Hora real
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.4.sp
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    modifier = Modifier.testTag("top_bar_date")
                )
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Normal,
                        fontFeatureSettings = "tnum"
                    ),
                    color = tokens.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.testTag("top_bar_clock")
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.align(Alignment.BottomCenter),
            thickness = 1.dp,
            color = tokens.divider.copy(alpha = 0.35f)
        )
    }
}

package com.example.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.ConsumptionUnit
import com.example.models.FuelEconomySummary
import com.example.models.LauncherSettings
import com.example.models.SpeedUnit
import com.example.models.TelemetrySnapshot
import com.example.models.TripHistoryRecord
import com.example.theme.LocalCruzeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FuelConsumptionDashboard(
    snapshot: TelemetrySnapshot,
    fuelSummary: FuelEconomySummary,
    tripHistory: List<TripHistoryRecord>,
    settings: LauncherSettings,
    gap: Dp,
    cardPadding: Dp,
    isCompactHeight: Boolean,
    onSaveCurrentTrip: () -> Unit,
    onResetCurrentTrip: () -> Unit,
    onResetOverallConsumption: (alsoClearHistory: Boolean) -> Unit,
    onDeleteTrip: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    var showResetOverallDialog by remember { mutableStateOf(false) }
    var alsoClearHistoryOnReset by remember { mutableStateOf(false) }

    val heroSize: TextUnit = if (isCompactHeight) 20.sp else 22.sp
    val canSaveCurrentTrip = fuelSummary.currentTripDistanceKm >= 0.05f ||
        fuelSummary.currentTripFuelLiters >= 0.01f

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("fuel_dashboard_root"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Cabeçalho da aba
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "COMBUSTÍVEL E MISTURA",
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.5.sp),
                color = tokens.textSecondary,
                maxLines = 1
            )
            Text(
                text = if (fuelSummary.isTripActive) {
                    "VIAGEM ATIVA • SALVAMENTO AUTOMÁTICO"
                } else {
                    "AGUARDANDO MOVIMENTO (≥ 3 KM/H)"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (fuelSummary.isTripActive) tokens.accentBright else tokens.textMuted,
                maxLines = 1
            )
        }

        // Área principal em duas colunas: Resumo empilhado à esquerda | Histórico Vertical em altura total à direita
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            // COLUNA ESQUERDA: 3 cards empilhados preenchendo toda a altura
            Column(
                modifier = Modifier
                    .weight(0.50f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 1. Consumo Geral Acumulado
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.90f)
                        .background(tokens.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, tokens.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("fuel_overall_card"),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "CONSUMO GERAL",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.accentBright,
                            maxLines = 1
                        )
                        Text(
                            text = "ACUMULADO",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textMuted,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            ConsumptionReadoutRow(
                                kmPerL = fuelSummary.overallConsumptionKmPerL,
                                unit = settings.consumptionUnit,
                                fontSize = heroSize,
                                highlightAccent = true
                            )
                            Text(
                                text = "Rodado: ${formatKm(fuelSummary.overallDistanceKm)} km  •  Gasto: ${formatLiters(fuelSummary.overallFuelLiters)} L",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { showResetOverallDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("fuel_reset_overall_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Zerar Geral", color = tokens.textPrimary, maxLines = 1)
                        }
                    }
                }

                // 2. Viagem Atual (com Salvar e Zerar)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1.38f)
                        .background(tokens.surface, RoundedCornerShape(12.dp))
                        .border(
                            1.dp,
                            if (fuelSummary.isTripActive) tokens.accent else tokens.border,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("fuel_current_trip_card"),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VIAGEM ATUAL",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.textSecondary,
                            maxLines = 1
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (fuelSummary.isTripActive) tokens.accentGlow else tokens.surfaceElevated
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (fuelSummary.isTripActive) "EM CURSO" else "PARADO",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (fuelSummary.isTripActive) tokens.accentBright else tokens.textMuted,
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        ConsumptionReadoutRow(
                            kmPerL = fuelSummary.currentTripConsumptionKmPerL,
                            unit = settings.consumptionUnit,
                            fontSize = heroSize,
                            highlightAccent = false
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${formatKm(fuelSummary.currentTripDistanceKm)} km  •  ${formatLiters(fuelSummary.currentTripFuelLiters)} L",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = tokens.textPrimary,
                                maxLines = 1
                            )
                            val avgSpeedStr = fuelSummary.currentTripAvgSpeedKmh?.let {
                                formatSpeed(it, settings.speedUnit)
                            } ?: "-- ${settings.speedUnit.suffix}"
                            Text(
                                text = "${formatTripDuration(fuelSummary.currentTripDurationMs)}  •  Méd $avgSpeedStr",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = tokens.textSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onSaveCurrentTrip,
                            enabled = canSaveCurrentTrip,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accent,
                                contentColor = tokens.playDiscContent
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("fuel_save_trip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BookmarkAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Salvar Viagem", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = onResetCurrentTrip,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(0.65f)
                                .minimumInteractiveComponentSize()
                                .testTag("fuel_reset_trip_button")
                        ) {
                            Text("Zerar", color = tokens.textPrimary, maxLines = 1)
                        }
                    }
                }

                // 3. Leitura Instantânea ao Vivo + Mistura
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.72f)
                        .background(tokens.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("fuel_live_card"),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "CONSUMO INSTANTÂNEO",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ConsumptionReadoutRow(
                            kmPerL = snapshot.fuelConsumptionKmPerL,
                            unit = settings.consumptionUnit,
                            fontSize = heroSize,
                            highlightAccent = false
                        )
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            val flowStr = snapshot.fuelRateLitersPerHour?.let {
                                String.format(Locale.US, "%.2f L/h", it)
                            } ?: "-- L/h"
                            val tankStr = snapshot.fuelLevelPercent?.let {
                                String.format(Locale.US, "%.0f%%", it)
                            } ?: "--%"
                            Text(
                                text = "Fluxo: $flowStr  •  Tanque: $tankStr",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val stftStr = snapshot.shortTermFuelTrimPercent?.let {
                                String.format(Locale.US, "%+.1f%%", it)
                            } ?: "--"
                            val ltftStr = snapshot.longTermFuelTrimPercent?.let {
                                String.format(Locale.US, "%+.1f%%", it)
                            } ?: "--"
                            Text(
                                text = "STFT: $stftStr  •  LTFT: $ltftStr",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = tokens.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // COLUNA DIREITA: Histórico de Viagens vertical ocupando toda a altura
            Column(
                modifier = Modifier
                    .weight(0.50f)
                    .fillMaxHeight()
                    .background(tokens.surface, RoundedCornerShape(12.dp))
                    .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("fuel_trip_history_panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "HISTÓRICO (${tripHistory.size})",
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                    Text(
                        text = "Salvo no veículo",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textMuted,
                        maxLines = 1
                    )
                }

                if (tripHistory.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("fuel_trip_history_empty"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DirectionsCar,
                                contentDescription = null,
                                tint = tokens.textMuted,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Nenhuma viagem salva ainda",
                                style = MaterialTheme.typography.titleSmall,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = "Ao rodar com OBD-II conectado, a viagem inicia automaticamente e aparece aqui.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("fuel_trip_history_list"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(tripHistory, key = { it.id }) { trip ->
                            TripHistoryRow(
                                trip = trip,
                                consumptionUnit = settings.consumptionUnit,
                                speedUnit = settings.speedUnit,
                                onDelete = { onDeleteTrip(trip.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showResetOverallDialog) {
        AlertDialog(
            onDismissRequest = { showResetOverallDialog = false },
            containerColor = tokens.surfaceElevated,
            title = {
                Text("Zerar Consumo Geral", color = tokens.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Deseja zerar os contadores acumulados de Consumo Geral exibidos na tela inicial?",
                        color = tokens.textSecondary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = alsoClearHistoryOnReset,
                            onCheckedChange = { alsoClearHistoryOnReset = it },
                            colors = CheckboxDefaults.colors(checkedColor = tokens.accent)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Apagar também o histórico de viagens salvas",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textPrimary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clearHistory = alsoClearHistoryOnReset
                        showResetOverallDialog = false
                        alsoClearHistoryOnReset = false
                        onResetOverallConsumption(clearHistory)
                    }
                ) {
                    Text("Zerar", color = tokens.warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetOverallDialog = false }) {
                    Text("Cancelar", color = tokens.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun ConsumptionReadoutRow(
    kmPerL: Float?,
    unit: ConsumptionUnit,
    fontSize: TextUnit,
    highlightAccent: Boolean
) {
    val tokens = LocalCruzeTokens.current
    val valueStr = formatConsumption(kmPerL, unit) ?: "--"
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = valueStr,
            style = MaterialTheme.typography.displayLarge.copy(
                fontSize = fontSize,
                lineHeight = fontSize,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = when {
                kmPerL == null -> tokens.textSecondary
                highlightAccent -> tokens.accentBright
                else -> tokens.textPrimary
            },
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = unit.suffix,
            style = MaterialTheme.typography.titleSmall,
            color = tokens.textSecondary,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 3.dp)
        )
    }
}

@Composable
private fun TripHistoryRow(
    trip: TripHistoryRecord,
    consumptionUnit: ConsumptionUnit,
    speedUnit: SpeedUnit,
    onDelete: () -> Unit
) {
    val tokens = LocalCruzeTokens.current
    val dateFmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.US) }
    val dateText = dateFmt.format(Date(trip.endedAtMs))
    val consumptionText = formatConsumption(trip.avgConsumptionKmPerL, consumptionUnit)
        ?.let { "$it ${consumptionUnit.suffix}" } ?: "--"
    val avgSpeedText = trip.avgSpeedKmh?.let { formatSpeed(it, speedUnit) } ?: "--"
    val maxSpeedText = formatSpeed(trip.maxSpeedKmh, speedUnit)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.surfaceElevated.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            .testTag("fuel_trip_item_${trip.id}"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1
                )
                if (trip.wasAutoSaved) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(tokens.accentGlow)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "AUTO",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = tokens.accentBright
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.accentGlow.copy(alpha = 0.7f))
                        .border(1.dp, tokens.accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = consumptionText,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = tokens.accentBright,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("fuel_delete_trip_${trip.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Excluir viagem",
                        tint = tokens.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${formatKm(trip.distanceKm)} km  •  ${formatLiters(trip.fuelLiters)} L  •  ${formatTripDuration(trip.durationMs)}",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Méd $avgSpeedText • Máx $maxSpeedText",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = tokens.textMuted,
                maxLines = 1
            )
        }
    }
}

private fun formatConsumption(kmPerL: Float?, unit: ConsumptionUnit): String? {
    if (kmPerL == null) return null
    val value = if (unit == ConsumptionUnit.KM_PER_L) {
        kmPerL
    } else {
        if (kmPerL > 0.1f) 100f / kmPerL else 0f
    }
    return String.format(Locale.US, "%.1f", value)
}

private fun formatKm(km: Float): String = String.format(Locale.US, "%.2f", km)

private fun formatLiters(liters: Float): String = String.format(Locale.US, "%.2f", liters)

private fun formatSpeed(kmh: Float, unit: SpeedUnit): String {
    val converted = if (unit == SpeedUnit.MPH) kmh * 0.621371f else kmh
    return "${converted.toInt()} ${unit.suffix}"
}

private fun formatTripDuration(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

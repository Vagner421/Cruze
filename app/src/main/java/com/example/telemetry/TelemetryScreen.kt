package com.example.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.ConsumptionUnit
import com.example.models.FuelEconomySummary
import com.example.models.LauncherSettings
import com.example.models.SensorHealthState
import com.example.models.SpeedDataOrigin
import com.example.models.SpeedUnit
import com.example.models.TelemetryCategory
import com.example.models.TelemetrySnapshot
import com.example.models.TripHistoryRecord
import com.example.theme.LocalCruzeTokens
import com.example.ui.components.RpmMicroGauge
import java.util.Locale

private data class TelemetryWidgetSpec(
    val label: String,
    val value: String? = null,
    val unit: String = "",
    val badge: String? = null,
    val highlightWarning: Boolean = false,
    val highlightAccent: Boolean = false
)

@Composable
fun TelemetryScreen(
    snapshot: TelemetrySnapshot,
    fuelSummary: FuelEconomySummary,
    tripHistory: List<TripHistoryRecord>,
    settings: LauncherSettings,
    initialCategory: TelemetryCategory = TelemetryCategory.ALL,
    onRefreshSensor: () -> Unit,
    onOpenObdConfig: () -> Unit,
    onOpenTelemetrySettings: () -> Unit,
    onSaveCurrentTrip: () -> Unit,
    onResetCurrentTrip: () -> Unit,
    onResetOverallConsumption: (alsoClearHistory: Boolean) -> Unit,
    onDeleteTrip: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("telemetry_screen")
    ) {
        val isCompactHeight = maxHeight < 430.dp
        val gap = if (isCompactHeight) 8.dp else 12.dp
        val tabHeight = if (isCompactHeight) 38.dp else 44.dp
        val heroFontSize = if (isCompactHeight) 36.sp else 48.sp
        val cardFontSize = if (isCompactHeight) 24.sp else 30.sp
        val cardPadding = if (isCompactHeight) 12.dp else 16.dp

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            // Cabeçalho de status real (OBD-II 00:1D:A5:68:98:8C / GPS / Sem dados)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val badgeColor = when (snapshot.healthState) {
                        SensorHealthState.CONNECTED -> tokens.accentBright
                        SensorHealthState.GPS_FALLBACK -> tokens.accent
                        SensorHealthState.CONNECTING,
                        SensorHealthState.RECOVERING -> tokens.warning
                        SensorHealthState.UNAVAILABLE -> tokens.textMuted
                        SensorHealthState.ERROR -> tokens.error
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                            .border(1.dp, badgeColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenObdConfig)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${snapshot.sourceType.displayName.uppercase()} • ${snapshot.healthState.label.uppercase()}",
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeColor,
                            maxLines = 1
                        )
                    }

                    snapshot.diagnosticMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRefreshSensor,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("telemetry_reconnect_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = tokens.accentBright)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reconectar", color = tokens.textPrimary, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onOpenObdConfig,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("telemetry_obd_config_button")
                    ) {
                        Icon(Icons.Rounded.BluetoothSearching, contentDescription = null, tint = tokens.accentBright)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Config. OBD-II", color = tokens.textPrimary, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onOpenTelemetrySettings,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = tokens.textSecondary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ajustes", color = tokens.textPrimary, maxLines = 1)
                    }
                }
            }

            // Abas fixas proporcionais (sem rolagem horizontal ou vertical)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryCategory.entries.forEach { category ->
                    val selected = category == selectedCategory
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(tabHeight)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) tokens.accentGlow else tokens.surface)
                            .border(1.dp, if (selected) tokens.accent else tokens.border, RoundedCornerShape(8.dp))
                            .clickable { selectedCategory = category }
                            .padding(horizontal = 6.dp)
                            .testTag("telemetry_cat_${category.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) tokens.accentBright else tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Área principal 100% proporcional ao tamanho da tela (ZERO rolagem)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("telemetry_widgets_grid"),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                when (selectedCategory) {
                    TelemetryCategory.ALL -> SummaryWidgetsGrid(
                        snapshot = snapshot,
                        settings = settings,
                        gap = gap,
                        heroFontSize = heroFontSize,
                        cardFontSize = cardFontSize,
                        cardPadding = cardPadding
                    )
                    TelemetryCategory.DRIVING -> DrivingWidgetsGrid(
                        snapshot = snapshot,
                        settings = settings,
                        gap = gap,
                        heroFontSize = heroFontSize,
                        cardFontSize = cardFontSize,
                        cardPadding = cardPadding
                    )
                    TelemetryCategory.FUEL -> FuelConsumptionDashboard(
                        snapshot = snapshot,
                        fuelSummary = fuelSummary,
                        tripHistory = tripHistory,
                        settings = settings,
                        gap = gap,
                        cardPadding = cardPadding,
                        isCompactHeight = isCompactHeight,
                        onSaveCurrentTrip = onSaveCurrentTrip,
                        onResetCurrentTrip = onResetCurrentTrip,
                        onResetOverallConsumption = onResetOverallConsumption,
                        onDeleteTrip = onDeleteTrip
                    )
                    TelemetryCategory.ENGINE -> EngineWidgetsGrid(
                        snapshot = snapshot,
                        gap = gap,
                        heroFontSize = heroFontSize,
                        cardFontSize = cardFontSize,
                        cardPadding = cardPadding
                    )
                    TelemetryCategory.AIR_ELECTRICAL -> AirElectricalWidgetsGrid(
                        snapshot = snapshot,
                        gap = gap,
                        heroFontSize = heroFontSize,
                        cardFontSize = cardFontSize,
                        cardPadding = cardPadding
                    )
                    TelemetryCategory.DIAGNOSTICS -> DiagnosticsWidgetsGrid(
                        snapshot = snapshot,
                        gap = gap,
                        heroFontSize = heroFontSize,
                        cardFontSize = cardFontSize,
                        cardPadding = cardPadding
                    )
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SummaryWidgetsGrid(
    snapshot: TelemetrySnapshot,
    settings: LauncherSettings,
    gap: Dp,
    heroFontSize: TextUnit,
    cardFontSize: TextUnit,
    cardPadding: Dp
) {
    val speedSpec = buildSpeedWidgetSpec(snapshot, settings)
    val consumptionSpec = buildConsumptionWidgetSpec(snapshot, settings, title = "CONSUMO")
    val coolantSpec = TelemetryWidgetSpec(
        label = "ARREFECIMENTO",
        value = snapshot.coolantTempCelsius?.toString(),
        unit = "°C",
        highlightWarning = (snapshot.coolantTempCelsius ?: 0) >= 105
    )
    val batteryValue = snapshot.batteryVoltage?.let { String.format(Locale.US, "%.1f", it) }
        ?: snapshot.controlModuleVoltage?.let { String.format(Locale.US, "%.1f", it) }
    val batteryNumeric = snapshot.batteryVoltage ?: snapshot.controlModuleVoltage
    val batterySpec = TelemetryWidgetSpec(
        label = "BATERIA / ECU",
        value = batteryValue,
        unit = "V",
        highlightWarning = batteryNumeric != null && batteryNumeric < 11.8f
    )
    val loadSpec = TelemetryWidgetSpec(
        label = "CARGA DO MOTOR",
        value = snapshot.engineLoadPercent?.let { String.format(Locale.US, "%.0f", it) },
        unit = "%"
    )
    val dtcSpec = TelemetryWidgetSpec(
        label = "DIAGNÓSTICO DTC",
        value = snapshot.dtcCount?.let { count ->
            if (snapshot.milOn == true) "$count • MIL" else "$count"
        },
        unit = if (snapshot.dtcCount != null) "falhas" else "",
        highlightWarning = snapshot.milOn == true || (snapshot.dtcCount ?: 0) > 0
    )

    // Linha 1: Velocidade + RPM (com gauge) + Consumo
    Row(
        modifier = Modifier
            .weight(1.15f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = speedSpec,
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        RpmHeroCard(
            rpmValue = snapshot.engineRpm,
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        TelemetryDataCard(
            spec = consumptionSpec,
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }

    // Linha 2: 4 widgets auxiliares proporcionais
    Row(
        modifier = Modifier
            .weight(0.85f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(coolantSpec, cardFontSize, cardPadding, Modifier.weight(1f).fillMaxHeight())
        TelemetryDataCard(batterySpec, cardFontSize, cardPadding, Modifier.weight(1f).fillMaxHeight())
        TelemetryDataCard(loadSpec, cardFontSize, cardPadding, Modifier.weight(1f).fillMaxHeight())
        TelemetryDataCard(dtcSpec, cardFontSize, cardPadding, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.DrivingWidgetsGrid(
    snapshot: TelemetrySnapshot,
    settings: LauncherSettings,
    gap: Dp,
    heroFontSize: TextUnit,
    cardFontSize: TextUnit,
    cardPadding: Dp
) {
    SectionSubtitle("CONDUÇÃO • VELOCIDADE E ROTAÇÃO")

    Row(
        modifier = Modifier
            .weight(1.2f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = buildSpeedWidgetSpec(snapshot, settings),
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        RpmHeroCard(
            rpmValue = snapshot.engineRpm,
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }

    Row(
        modifier = Modifier
            .weight(0.8f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "CARGA DO MOTOR",
                value = snapshot.engineLoadPercent?.let { String.format(Locale.US, "%.0f", it) },
                unit = "%"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "BORBOLETA (TPS)",
                value = snapshot.throttlePositionPercent?.let { String.format(Locale.US, "%.0f", it) },
                unit = "%"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "AVANÇO IGNIÇÃO",
                value = snapshot.timingAdvanceDegrees?.let { String.format(Locale.US, "%.1f", it) },
                unit = "°"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.EngineWidgetsGrid(
    snapshot: TelemetrySnapshot,
    gap: Dp,
    heroFontSize: TextUnit,
    cardFontSize: TextUnit,
    cardPadding: Dp
) {
    SectionSubtitle("MOTOR E TEMPERATURAS")

    Row(
        modifier = Modifier
            .weight(1.1f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "ARREFECIMENTO",
                value = snapshot.coolantTempCelsius?.toString(),
                unit = "°C",
                highlightWarning = (snapshot.coolantTempCelsius ?: 0) >= 105
            ),
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "TEMP. DO ÓLEO",
                value = snapshot.engineOilTempCelsius?.toString(),
                unit = "°C",
                highlightWarning = (snapshot.engineOilTempCelsius ?: 0) >= 125
            ),
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }

    Row(
        modifier = Modifier
            .weight(0.9f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "AR DE ADMISSÃO (IAT)",
                value = snapshot.intakeAirTempCelsius?.toString(),
                unit = "°C"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "TEMP. AMBIENTE",
                value = snapshot.ambientAirTempCelsius?.toString(),
                unit = "°C"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "TEMPO LIGADO",
                value = snapshot.engineRunTimeSeconds?.let { sec ->
                    "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
                },
                unit = "min"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AirElectricalWidgetsGrid(
    snapshot: TelemetrySnapshot,
    gap: Dp,
    heroFontSize: TextUnit,
    cardFontSize: TextUnit,
    cardPadding: Dp
) {
    SectionSubtitle("ADMISSÃO, PRESSÃO E ELÉTRICA")

    Row(
        modifier = Modifier
            .weight(1.1f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "BATERIA (ADAPTADOR)",
                value = snapshot.batteryVoltage?.let { String.format(Locale.US, "%.1f", it) },
                unit = "V",
                highlightWarning = snapshot.batteryVoltage != null && snapshot.batteryVoltage < 11.8f
            ),
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "TENSÃO ECU",
                value = snapshot.controlModuleVoltage?.let { String.format(Locale.US, "%.2f", it) },
                unit = "V",
                highlightWarning = snapshot.controlModuleVoltage != null && snapshot.controlModuleVoltage < 11.8f
            ),
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }

    Row(
        modifier = Modifier
            .weight(0.9f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "PRESSÃO COLETOR (MAP)",
                value = snapshot.intakeManifoldPressureKpa?.toString(),
                unit = "kPa"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "FLUXO DE AR (MAF)",
                value = snapshot.mafAirFlowGramsPerSec?.let { String.format(Locale.US, "%.2f", it) },
                unit = "g/s"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "PRESSÃO BAROMÉTRICA",
                value = snapshot.barometricPressureKpa?.toString(),
                unit = "kPa"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.DiagnosticsWidgetsGrid(
    snapshot: TelemetrySnapshot,
    gap: Dp,
    heroFontSize: TextUnit,
    cardFontSize: TextUnit,
    cardPadding: Dp
) {
    SectionSubtitle("DIAGNÓSTICO DA ECU")

    Row(
        modifier = Modifier
            .weight(1.1f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "LUZ DE INJEÇÃO (MIL)",
                value = snapshot.milOn?.let { mil -> if (mil) "ATIVA" else "Normal" },
                highlightWarning = snapshot.milOn == true,
                highlightAccent = snapshot.milOn == false
            ),
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "CÓDIGOS DE FALHA (DTC)",
                value = snapshot.dtcCount?.toString(),
                unit = if (snapshot.dtcCount != null) "registros" else "",
                highlightWarning = (snapshot.dtcCount ?: 0) > 0
            ),
            valueFontSize = heroFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }

    Row(
        modifier = Modifier
            .weight(0.9f)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "DISTÂNCIA COM MIL",
                value = snapshot.distanceWithMilKm?.toString(),
                unit = "km"
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        TelemetryDataCard(
            spec = TelemetryWidgetSpec(
                label = "SENSORES ATIVOS ECU",
                value = if (snapshot.supportedPidCount > 0) snapshot.supportedPidCount.toString() else null,
                unit = if (snapshot.supportedPidCount > 0) "PIDs" else ""
            ),
            valueFontSize = cardFontSize,
            cardPadding = cardPadding,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
}

@Composable
private fun SectionSubtitle(title: String) {
    val tokens = LocalCruzeTokens.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.5.sp),
        color = tokens.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun TelemetryDataCard(
    spec: TelemetryWidgetSpec,
    valueFontSize: TextUnit,
    cardPadding: Dp,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val borderColor: Color = when {
        spec.highlightWarning -> tokens.warning
        spec.highlightAccent -> tokens.accent
        else -> tokens.border
    }
    val valueColor: Color = when {
        spec.highlightWarning -> tokens.warning
        spec.highlightAccent -> tokens.accentBright
        else -> tokens.textPrimary
    }

    Column(
        modifier = modifier
            .background(tokens.surface, RoundedCornerShape(12.dp))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(cardPadding),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (spec.badge != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = spec.badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accentBright,
                    maxLines = 1
                )
            }
        }

        if (spec.value != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = spec.value,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = valueFontSize,
                        lineHeight = valueFontSize
                    ),
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (spec.unit.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = spec.unit,
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(1.dp))
        }
    }
}

@Composable
private fun RpmHeroCard(
    rpmValue: Float?,
    valueFontSize: TextUnit,
    cardPadding: Dp,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val rpmText = rpmValue?.let { String.format(Locale.US, "%.1f", it / 1000f) }

    Column(
        modifier = modifier
            .background(tokens.surface, RoundedCornerShape(12.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
            .padding(cardPadding),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.telemetry_rpm_label),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (rpmText != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = rpmText,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = valueFontSize,
                        lineHeight = valueFontSize
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.telemetry_rpm_unit),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
        } else {
            Spacer(modifier = Modifier.height(1.dp))
        }

        RpmMicroGauge(rpmValue = rpmValue)
    }
}

@Composable
private fun buildSpeedWidgetSpec(
    snapshot: TelemetrySnapshot,
    settings: LauncherSettings
): TelemetryWidgetSpec {
    val speedStr = snapshot.speedKmh?.let { kmh ->
        val v = if (settings.speedUnit == SpeedUnit.MPH) kmh * 0.621371f else kmh
        v.toInt().toString()
    }
    val badge = when (snapshot.speedOrigin) {
        SpeedDataOrigin.GPS -> "VIA GPS"
        SpeedDataOrigin.OBD2 -> "OBD-II"
        SpeedDataOrigin.OTHER_SENSOR -> snapshot.sourceType.displayName.uppercase()
        SpeedDataOrigin.NONE -> null
    }
    return TelemetryWidgetSpec(
        label = stringResource(R.string.telemetry_speed_label),
        value = speedStr,
        unit = if (speedStr != null) settings.speedUnit.suffix else "",
        badge = badge
    )
}

private fun buildConsumptionWidgetSpec(
    snapshot: TelemetrySnapshot,
    settings: LauncherSettings,
    title: String
): TelemetryWidgetSpec {
    val consumptionStr = snapshot.fuelConsumptionKmPerL?.let { kml ->
        if (settings.consumptionUnit == ConsumptionUnit.KM_PER_L) {
            String.format(Locale.US, "%.1f", kml)
        } else {
            val l100 = if (kml > 0.1f) 100f / kml else 0f
            String.format(Locale.US, "%.1f", l100)
        }
    }
    return TelemetryWidgetSpec(
        label = title,
        value = consumptionStr,
        unit = if (consumptionStr != null) settings.consumptionUnit.suffix else ""
    )
}

package com.example.telemetry

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.models.LauncherSettings
import com.example.models.ObdConnectionDiagnostics
import com.example.models.ObdConnectionStage
import com.example.models.ObdErrorCode
import com.example.models.SensorHealthState
import com.example.models.TelemetrySnapshot
import com.example.theme.LocalCruzeTokens

@Composable
fun ObdConfigScreen(
    diagnostics: ObdConnectionDiagnostics,
    snapshot: TelemetrySnapshot,
    settings: LauncherSettings,
    onBack: () -> Unit,
    onReconnectNow: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onSaveMac: (String) -> Unit,
    onToggleGpsFallback: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val context = LocalContext.current
    var macInput by remember(settings.obdBluetoothMac) { mutableStateOf(settings.obdBluetoothMac) }

    LaunchedEffect(Unit) {
        onRefreshDiagnostics()
    }

    val statusColor = when (diagnostics.stage) {
        ObdConnectionStage.CONNECTED -> tokens.accentBright
        ObdConnectionStage.FAILED -> tokens.error
        ObdConnectionStage.CONNECTING_SOCKET,
        ObdConnectionStage.INITIALIZING_ELM327,
        ObdConnectionStage.DISCOVERING_PIDS -> tokens.warning
        else -> tokens.textSecondary
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 10.dp)
            .testTag("obd_config_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Cabeçalho superior da tela OBD-II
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
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("obd_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar", tint = tokens.textPrimary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Voltar", color = tokens.textPrimary)
                }

                Column {
                    Text(
                        text = "CONFIGURAÇÃO E DIAGNÓSTICO OBD-II",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Etapa: ${diagnostics.stage.label} • Tentativas: ${diagnostics.attemptCount}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(statusColor.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                        .border(1.dp, statusColor.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = if (snapshot.healthState == SensorHealthState.CONNECTED) {
                            "OBD-II CONECTADO"
                        } else {
                            diagnostics.lastErrorCode.label.uppercase()
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = onReconnectNow,
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("obd_reconnect_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = tokens.backgroundTop, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Testar Conexão Agora", color = tokens.backgroundTop, maxLines = 1)
                }
            }
        }

        // Corpo 2 colunas horizontais 2DIN
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // COLUNA ESQUERDA: Checklist de pré-requisitos, MAC e Dispositivos Pareados
            LazyColumn(
                modifier = Modifier
                    .weight(0.46f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "VERIFICAÇÃO DO SISTEMA",
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.textSecondary
                        )
                        DiagnosticCheckRow(
                            label = "Permissão Bluetooth (Android)",
                            ok = diagnostics.bluetoothPermissionGranted,
                            detail = if (diagnostics.bluetoothPermissionGranted) "Autorizada" else "Pendente"
                        )
                        DiagnosticCheckRow(
                            label = "Adaptador Bluetooth Ligado",
                            ok = diagnostics.bluetoothAdapterAvailable && diagnostics.bluetoothEnabled,
                            detail = when {
                                !diagnostics.bluetoothAdapterAvailable -> "Hardware BT ausente"
                                diagnostics.bluetoothEnabled -> "Ativado"
                                else -> "Desligado"
                            }
                        )
                        DiagnosticCheckRow(
                            label = "Pareamento com ${diagnostics.targetMac}",
                            ok = diagnostics.isDeviceBonded,
                            detail = if (diagnostics.isDeviceBonded) {
                                "Pareado (${diagnostics.bondedDeviceName ?: "OBD-II"})"
                            } else {
                                "Não pareado"
                            }
                        )
                        DiagnosticCheckRow(
                            label = "Protocolo ELM327 / ECU",
                            ok = diagnostics.stage == ObdConnectionStage.CONNECTED,
                            detail = if (diagnostics.elmVersion != null) {
                                "${diagnostics.elmVersion} • ${diagnostics.supportedPidsCount} PIDs"
                            } else {
                                "Sem resposta"
                            }
                        )
                    }
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ENDEREÇO MAC DO ADAPTADOR",
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.textSecondary
                        )
                        OutlinedTextField(
                            value = macInput,
                            onValueChange = { macInput = it.uppercase() },
                            singleLine = true,
                            label = { Text("MAC Bluetooth OBD-II") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = tokens.accent,
                                unfocusedBorderColor = tokens.border,
                                focusedTextColor = tokens.textPrimary,
                                unfocusedTextColor = tokens.textPrimary,
                                focusedLabelColor = tokens.accentBright,
                                unfocusedLabelColor = tokens.textSecondary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("obd_mac_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onSaveMac(macInput) },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("obd_save_mac_button")
                            ) {
                                Text("Salvar e Conectar", color = tokens.backgroundTop, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    macInput = LauncherSettings.DEFAULT_OBD_MAC
                                    onSaveMac(LauncherSettings.DEFAULT_OBD_MAC)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Padrão", color = tokens.textPrimary, maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Velocidade via GPS enquanto desconectado",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textSecondary,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Switch(
                                checked = settings.useGpsSpeedFallback,
                                onCheckedChange = onToggleGpsFallback,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = tokens.backgroundTop,
                                    checkedTrackColor = tokens.accentBright,
                                    uncheckedThumbColor = tokens.textSecondary,
                                    uncheckedTrackColor = tokens.border
                                )
                            )
                        }
                    }
                }

                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "DISPOSITIVOS PAREADOS NO ANDROID (${diagnostics.bondedDevices.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.textSecondary
                        )
                        if (diagnostics.bondedDevices.isEmpty()) {
                            Text(
                                text = "Nenhum dispositivo Bluetooth pareado encontrado. Abra as configurações Bluetooth do Android para parear o adaptador.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textMuted
                            )
                        }
                    }
                }

                items(diagnostics.bondedDevices, key = { it.mac }) { dev ->
                    val selected = dev.mac.equals(settings.obdBluetoothMac, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) tokens.accentGlow else tokens.surface)
                            .border(1.dp, if (selected) tokens.accent else tokens.border, RoundedCornerShape(10.dp))
                            .clickable {
                                macInput = dev.mac
                                onSaveMac(dev.mac)
                            }
                            .minimumInteractiveComponentSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.Rounded.Bluetooth,
                                contentDescription = null,
                                tint = if (selected) tokens.accentBright else tokens.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(dev.name, style = MaterialTheme.typography.bodyLarge, color = tokens.textPrimary)
                                Text(dev.mac, style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                            }
                        }
                        Text(
                            text = if (selected) "EM USO" else "SELECIONAR",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) tokens.accentBright else tokens.textSecondary
                        )
                    }
                }
            }

            // COLUNA DIREITA: Detalhe do erro, passo a passo do que fazer e log ao vivo
            Column(
                modifier = Modifier
                    .weight(0.54f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Card principal: Erro detalhado e O Que Fazer
                Column(
                    modifier = Modifier
                        .weight(0.68f)
                        .fillMaxWidth()
                        .background(tokens.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, statusColor.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = when (diagnostics.stage) {
                                ObdConnectionStage.CONNECTED -> Icons.Rounded.CheckCircle
                                ObdConnectionStage.FAILED -> Icons.Rounded.ErrorOutline
                                else -> Icons.Rounded.WarningAmber
                            },
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = diagnostics.recommendedActionTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = tokens.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (!diagnostics.lastErrorTechnicalDetail.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tokens.error.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                .border(1.dp, tokens.error.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Detalhe técnico: ${diagnostics.lastErrorTechnicalDetail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = "O QUE FAZER:",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.accentBright
                    )

                    val stepsToShow = if (diagnostics.recommendedSteps.isEmpty()) {
                        listOf(
                            "1. Ligue a ignição do veículo (estágio ON).",
                            "2. Confirme o pareamento do adaptador ${diagnostics.targetMac} nas Configurações Bluetooth do Android.",
                            "3. Toque em 'Testar Conexão Agora'."
                        )
                    } else {
                        diagnostics.recommendedSteps
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(stepsToShow) { step ->
                            Text(
                                text = step,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textPrimary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (diagnostics.lastErrorCode == ObdErrorCode.PERMISSION_MISSING || !diagnostics.bluetoothPermissionGranted) {
                            Button(
                                onClick = onRequestBluetoothPermission,
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.warning),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("obd_request_permission_button")
                            ) {
                                Text("Autorizar Bluetooth", color = tokens.backgroundTop, maxLines = 1)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val btIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(btIntent)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("obd_open_android_bt_button")
                        ) {
                            Icon(Icons.Rounded.SettingsBluetooth, contentDescription = null, tint = tokens.accentBright, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Abrir Bluetooth do Android", color = tokens.textPrimary, maxLines = 1)
                        }
                    }
                }

                // Painel inferior: Log ao vivo das tentativas
                Column(
                    modifier = Modifier
                        .weight(0.32f)
                        .fillMaxWidth()
                        .background(tokens.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "REGISTRO DAS TENTATIVAS OBD-II",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.textSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (diagnostics.recentEvents.isEmpty()) {
                        Text(
                            text = "Aguardando eventos de conexão…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textMuted
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            items(diagnostics.recentEvents) { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = tokens.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCheckRow(
    label: String,
    ok: Boolean,
    detail: String
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (ok) tokens.accentBright else tokens.warning,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.labelMedium,
            color = if (ok) tokens.accentBright else tokens.warning,
            maxLines = 1
        )
    }
}

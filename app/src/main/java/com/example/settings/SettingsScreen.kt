package com.example.settings

import android.content.Intent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.diagnostics.DiagnosticLogEntry
import com.example.models.AccentIntensity
import com.example.models.ConsumptionUnit
import com.example.models.FontScalePreset
import com.example.models.LauncherAppInfo
import com.example.models.LauncherSettings
import com.example.models.RepeatMode
import com.example.models.SensorHealthState
import com.example.models.ShortcutConfig
import com.example.models.ShortcutKind
import com.example.models.ShortcutSlot
import com.example.models.SpeedUnit
import com.example.models.TelemetrySnapshot
import com.example.models.TelemetrySourceType
import com.example.models.ThemeMode
import com.example.BuildConfig
import com.example.theme.LocalCruzeTokens
import com.example.update.AppReleaseInfo
import com.example.update.AppUpdateState

enum class SettingsCategory(val title: String) {
    APPEARANCE("Aparência"),
    MUSIC("Música"),
    TELEMETRY("Telemetria"),
    ALERTS("Alertas"),
    SHORTCUTS("Atalhos"),
    SYSTEM("Sistema")
}

@Composable
fun SettingsScreen(
    settings: LauncherSettings,
    telemetrySnapshot: TelemetrySnapshot,
    installedApps: List<LauncherAppInfo>,
    diagnosticLogs: List<DiagnosticLogEntry>,
    recoveryCount: Int,
    initialCategory: SettingsCategory = SettingsCategory.APPEARANCE,
    onUpdateSettings: ((LauncherSettings) -> LauncherSettings) -> Unit,
    onSaveShortcut: (ShortcutConfig) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenObdConfig: () -> Unit,
    onExportLogsText: () -> String,
    onClearLogs: () -> Unit,
    onResetSettings: () -> Unit,
    onRestoreDismissedAlerts: () -> Unit = {},
    currentAppVersionName: String = BuildConfig.VERSION_NAME,
    currentAppVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
    appUpdateState: AppUpdateState = AppUpdateState.Idle,
    onCheckForAppUpdate: (String) -> Unit = {},
    onDownloadAndInstallUpdate: (AppReleaseInfo) -> Unit = {},
    onInstallPendingUpdate: () -> Unit = {},
    onOpenInstallPermissionSettings: () -> Unit = {},
    onCancelAppUpdateDownload: () -> Unit = {},
    onDismissAppUpdateState: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val context = LocalContext.current
    var activeCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var showConfirmReset by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var editingShortcutSlot by remember { mutableStateOf<ShortcutSlot?>(null) }

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 10.dp)
            .testTag("settings_screen")
    ) {
        // Categorias laterais
        Column(
            modifier = Modifier
                .width(196.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsCategory.entries.forEach { cat ->
                val selected = cat == activeCategory
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) tokens.accentGlow else tokens.surface)
                        .border(1.dp, if (selected) tokens.accent else tokens.border, RoundedCornerShape(8.dp))
                        .clickable { activeCategory = cat }
                        .padding(horizontal = 14.dp)
                        .testTag("settings_cat_${cat.name.lowercase()}"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = cat.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) tokens.accentBright else tokens.textSecondary
                    )
                }
            }
        }

        VerticalDivider(modifier = Modifier.fillMaxHeight(), thickness = 1.dp, color = tokens.divider)

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (activeCategory) {
                SettingsCategory.APPEARANCE -> {
                    item {
                        SettingOptionRow(
                            title = "Tema da interface",
                            subtitle = "Claro (Dia) usa fundo mineral fosco para reduzir reflexo solar",
                            options = ThemeMode.entries.map { it.label },
                            selectedIndex = ThemeMode.entries.indexOf(settings.themeMode),
                            onSelect = { idx ->
                                onUpdateSettings { it.copy(themeMode = ThemeMode.entries[idx]) }
                            },
                            optionTestTagPrefix = "settings_theme"
                        )
                    }
                    item {
                        SettingOptionRow(
                            title = "Papel de parede da Home",
                            subtitle = "Dica: segure o dedo no carro na Home para alternar rapidamente",
                            options = com.example.models.WallpaperVariant.entries.map { it.label },
                            selectedIndex = com.example.models.WallpaperVariant.entries.indexOf(settings.wallpaperVariant),
                            onSelect = { idx ->
                                onUpdateSettings {
                                    it.copy(wallpaperVariant = com.example.models.WallpaperVariant.entries[idx])
                                }
                            },
                            optionTestTagPrefix = "settings_wallpaper"
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Fundo preto absoluto (Modo Escuro)",
                            subtitle = "Substitui o azul-petróleo de estúdio por preto puro de alto contraste",
                            checked = settings.pureBlackBackground,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(pureBlackBackground = v) } }
                        )
                    }
                    item {
                        SettingOptionRow(
                            title = "Intensidade do azul-gelo",
                            options = AccentIntensity.entries.map { it.label },
                            selectedIndex = AccentIntensity.entries.indexOf(settings.accentIntensity),
                            onSelect = { idx ->
                                onUpdateSettings { it.copy(accentIntensity = AccentIntensity.entries[idx]) }
                            }
                        )
                    }
                    item {
                        SettingSliderRow(
                            title = "Brilho da interface (${(settings.interfaceBrightness * 100).toInt()}%)",
                            value = settings.interfaceBrightness,
                            range = 0.45f..1.0f,
                            onValueChange = { v -> onUpdateSettings { it.copy(interfaceBrightness = v) } }
                        )
                    }
                    item {
                        SettingOptionRow(
                            title = "Tamanho da fonte",
                            options = FontScalePreset.entries.map { it.label },
                            selectedIndex = FontScalePreset.entries.indexOf(settings.fontScale),
                            onSelect = { idx ->
                                onUpdateSettings { it.copy(fontScale = FontScalePreset.entries[idx]) }
                            }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Exibir capa do álbum",
                            subtitle = "Ocultar capa mantém apenas o visual minimalista de texto",
                            checked = settings.showAlbumArt,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(showAlbumArt = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Modo noturno automático",
                            subtitle = "Atenua levemente a luminosidade entre 18h e 06h",
                            checked = settings.autoNightMode,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(autoNightMode = v) } }
                        )
                    }
                }

                SettingsCategory.MUSIC -> {
                    item {
                        SettingSwitchRow(
                            title = "Retomar última faixa",
                            subtitle = "Restaura música e posição salva ao iniciar a central",
                            checked = settings.resumeLastTrack,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(resumeLastTrack = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Reprodução automática ao ligar",
                            subtitle = "Inicia a reprodução imediatamente após a inicialização",
                            checked = settings.autoPlayOnStart,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(autoPlayOnStart = v) } }
                        )
                    }
                    item {
                        SettingOptionRow(
                            title = "Modo repetir padrão",
                            options = listOf("Parar ao fim da pasta", "Repetir pasta", "Repetir faixa"),
                            selectedIndex = RepeatMode.entries.indexOf(settings.defaultRepeatMode),
                            onSelect = { idx ->
                                onUpdateSettings { it.copy(defaultRepeatMode = RepeatMode.entries[idx]) }
                            }
                        )
                    }
                    item {
                        SettingSliderRow(
                            title = "Volume inicial (${(settings.initialVolume * 100).toInt()}%)",
                            value = settings.initialVolume,
                            range = 0.1f..1.0f,
                            onValueChange = { v -> onUpdateSettings { it.copy(initialVolume = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Normalização de volume",
                            subtitle = "Equilibra transições entre arquivos locais diferentes",
                            checked = settings.volumeNormalization,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(volumeNormalization = v) } }
                        )
                    }
                    item {
                        val crossfadeLabel = if (settings.crossfadeSeconds == 0) {
                            "Desativado"
                        } else {
                            "${settings.crossfadeSeconds} s"
                        }
                        SettingSliderRow(
                            title = "Transição entre músicas (crossfade): $crossfadeLabel",
                            value = settings.crossfadeSeconds.toFloat(),
                            range = LauncherSettings.MIN_CROSSFADE_SECONDS.toFloat()..LauncherSettings.MAX_CROSSFADE_SECONDS.toFloat(),
                            onValueChange = { v ->
                                val seconds = kotlin.math.round(v).toInt().coerceIn(
                                    LauncherSettings.MIN_CROSSFADE_SECONDS,
                                    LauncherSettings.MAX_CROSSFADE_SECONDS
                                )
                                if (seconds != settings.crossfadeSeconds) {
                                    onUpdateSettings { it.copy(crossfadeSeconds = seconds) }
                                }
                            },
                            steps = LauncherSettings.MAX_CROSSFADE_SECONDS - LauncherSettings.MIN_CROSSFADE_SECONDS - 1,
                            testTag = "settings_crossfade_slider"
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Biblioteca musical local",
                            subtitle = "Gerenciar pastas, indexação e quarentena de arquivos",
                            buttonLabel = "Abrir Biblioteca",
                            onClick = onOpenLibrary
                        )
                    }
                }

                SettingsCategory.TELEMETRY -> {
                    item {
                        SettingSwitchRow(
                            title = "Velocidade via GPS antes do OBD-II",
                            subtitle = "Exibe velocidade do GPS até o adaptador OBD-II concluir a conexão",
                            checked = settings.useGpsSpeedFallback,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(useGpsSpeedFallback = v) } },
                            testTag = "settings_gps_fallback_switch"
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Diagnóstico e Configuração OBD-II",
                            subtitle = "MAC configurado: ${settings.obdBluetoothMac} • Ver erro detalhado e pareamento",
                            buttonLabel = "Abrir Painel",
                            onClick = onOpenObdConfig,
                            testTag = "settings_open_obd_config"
                        )
                    }
                    item {
                        SettingOptionRow(
                            title = "Unidade de velocidade",
                            options = SpeedUnit.entries.map { it.suffix },
                            selectedIndex = SpeedUnit.entries.indexOf(settings.speedUnit),
                            onSelect = { idx ->
                                onUpdateSettings { it.copy(speedUnit = SpeedUnit.entries[idx]) }
                            }
                        )
                    }
                    item {
                        SettingOptionRow(
                            title = "Unidade de consumo",
                            options = ConsumptionUnit.entries.map { it.suffix },
                            selectedIndex = ConsumptionUnit.entries.indexOf(settings.consumptionUnit),
                            onSelect = { idx ->
                                onUpdateSettings { it.copy(consumptionUnit = ConsumptionUnit.entries[idx]) }
                            }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Mostrar RPM do motor",
                            subtitle = "Exibe microgauge de rotação na Home",
                            checked = settings.showRpmGauge,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(showRpmGauge = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Mostrar temperatura do motor",
                            subtitle = "Exibe temperatura numérica do líquido de arrefecimento",
                            checked = settings.showEngineTemp,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(showEngineTemp = v) } }
                        )
                    }
                    item {
                        val realSources = TelemetrySourceType.entries
                        val idx = realSources.indexOf(settings.telemetrySource).coerceAtLeast(0)
                        SettingOptionRow(
                            title = "Fonte de dados reais",
                            options = realSources.map { it.displayName },
                            selectedIndex = idx,
                            onSelect = { selectedIdx ->
                                onUpdateSettings { it.copy(telemetrySource = realSources[selectedIdx]) }
                            }
                        )
                    }
                    item {
                        SettingSliderRow(
                            title = "Calibração de velocidade (${String.format("%.2fx", settings.speedCalibrationFactor)})",
                            value = settings.speedCalibrationFactor,
                            range = 0.90f..1.10f,
                            onValueChange = { v -> onUpdateSettings { it.copy(speedCalibrationFactor = v) } }
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Estado atual: ${telemetrySnapshot.healthState.label}",
                            subtitle = telemetrySnapshot.diagnosticMessage ?: "Sem mensagem adicional",
                            buttonLabel = "OK",
                            onClick = {}
                        )
                    }
                }

                SettingsCategory.ALERTS -> {
                    item {
                        SettingSwitchRow(
                            title = "Alertas inteligentes na Home",
                            subtitle = "Exibe notificação centralizada acima da barra inferior apenas na tela Home",
                            checked = settings.alertsEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertsEnabled = v) } },
                            testTag = "settings_alerts_master_switch"
                        )
                    }
                    item {
                        SettingSliderRow(
                            title = "Aviso de combustível baixo: ${settings.fuelAlertWarningPercent}%",
                            value = settings.fuelAlertWarningPercent.toFloat(),
                            range = LauncherSettings.MIN_FUEL_WARNING_PERCENT.toFloat()..LauncherSettings.MAX_FUEL_WARNING_PERCENT.toFloat(),
                            onValueChange = { v ->
                                val warn = kotlin.math.round(v).toInt().coerceIn(
                                    LauncherSettings.MIN_FUEL_WARNING_PERCENT,
                                    LauncherSettings.MAX_FUEL_WARNING_PERCENT
                                )
                                if (warn != settings.fuelAlertWarningPercent) {
                                    onUpdateSettings { current ->
                                        val adjustedCrit = current.fuelAlertCriticalPercent
                                            .coerceAtMost((warn - 1).coerceAtLeast(LauncherSettings.MIN_FUEL_CRITICAL_PERCENT))
                                        current.copy(
                                            fuelAlertWarningPercent = warn,
                                            fuelAlertCriticalPercent = adjustedCrit
                                        )
                                    }
                                }
                            },
                            steps = LauncherSettings.MAX_FUEL_WARNING_PERCENT - LauncherSettings.MIN_FUEL_WARNING_PERCENT - 1,
                            testTag = "settings_fuel_warning_slider"
                        )
                    }
                    item {
                        val maxCrit = (settings.fuelAlertWarningPercent - 1)
                            .coerceAtLeast(LauncherSettings.MIN_FUEL_CRITICAL_PERCENT)
                            .coerceAtMost(LauncherSettings.MAX_FUEL_CRITICAL_PERCENT)
                        val safeCritVal = settings.fuelAlertCriticalPercent.coerceIn(
                            LauncherSettings.MIN_FUEL_CRITICAL_PERCENT,
                            maxCrit
                        )
                        val stepCount = (maxCrit - LauncherSettings.MIN_FUEL_CRITICAL_PERCENT - 1).coerceAtLeast(0)
                        SettingSliderRow(
                            title = "Reserva crítica de combustível: ${safeCritVal}%",
                            value = safeCritVal.toFloat(),
                            range = LauncherSettings.MIN_FUEL_CRITICAL_PERCENT.toFloat()..maxCrit.toFloat(),
                            onValueChange = { v ->
                                val crit = kotlin.math.round(v).toInt().coerceIn(
                                    LauncherSettings.MIN_FUEL_CRITICAL_PERCENT,
                                    maxCrit
                                )
                                if (crit != settings.fuelAlertCriticalPercent) {
                                    onUpdateSettings { it.copy(fuelAlertCriticalPercent = crit) }
                                }
                            },
                            steps = stepCount,
                            testTag = "settings_fuel_critical_slider"
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Luz de injeção acesa (MIL)",
                            subtitle = "Mantém aviso crítico se a luz MIL acender • Códigos DTC ficam ocultos da tela",
                            checked = settings.alertMilEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertMilEnabled = v) } },
                            testTag = "settings_alert_mil_switch"
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Falha crítica de carga (< 11,8 V ligada)",
                            subtitle = "Exige 3 leituras seguidas com motor ligado para evitar alertas de partida",
                            checked = settings.alertBatteryCriticalRunningEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertBatteryCriticalRunningEnabled = v) } },
                            testTag = "settings_alert_battery_crit_switch"
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Bateria baixa com motor desligado",
                            subtitle = "Desativado por padrão para evitar avisos frequentes com acessórios ligados",
                            checked = settings.alertBatteryOffEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertBatteryOffEnabled = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Sobretensão do alternador (> 15,2 V)",
                            subtitle = "Desativado por padrão; exige leituras consecutivas para confirmar",
                            checked = settings.alertBatteryHighEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertBatteryHighEnabled = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Superaquecimento do motor (110 / 115 °C)",
                            subtitle = "Calibrado para o Cruze 1.8 Ecotec (105–108 °C é normal)",
                            checked = settings.alertCoolantEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertCoolantEnabled = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Motor abaixo da temperatura (termostato)",
                            subtitle = "Avisa abaixo de 82 °C após aquecimento (possível P0128)",
                            checked = settings.alertColdThermostatEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertColdThermostatEnabled = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Temperatura do óleo elevada",
                            subtitle = "Avisa a partir de 120 °C e alerta crítico em 130 °C",
                            checked = settings.alertOilEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertOilEnabled = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Mistura alterada (LTFT / PCV)",
                            subtitle = "Monitora entrada falsa de ar e diafragma PCV do Cruze 1.8",
                            checked = settings.alertFuelTrimEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertFuelTrimEnabled = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Ar de admissão quente",
                            subtitle = "Avisa acima de 65 °C com veículo em movimento",
                            checked = settings.alertIntakeHotEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertIntakeHotEnabled = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Rotação muito elevada",
                            subtitle = "Avisa próximo da faixa de corte (≥ 6200 rpm)",
                            checked = settings.alertRpmHighEnabled,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(alertRpmHighEnabled = v) } }
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Avisos fechados manualmente",
                            subtitle = "Reexibe imediatamente qualquer alerta ainda ativo que você tenha fechado com o X",
                            buttonLabel = "Reexibir",
                            onClick = onRestoreDismissedAlerts,
                            testTag = "settings_restore_dismissed_alerts"
                        )
                    }
                }

                SettingsCategory.SHORTCUTS -> {
                    item {
                        SettingActionRow(
                            title = "ATALHO 1 (Barra inferior — somente texto)",
                            subtitle = "Atual: ${settings.shortcut1.kind.label} (${settings.shortcut1.displayLabel()})",
                            buttonLabel = "Configurar",
                            onClick = { editingShortcutSlot = ShortcutSlot.SHORTCUT_1 },
                            testTag = "settings_edit_shortcut_1"
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "ATALHO 2 (Barra inferior — somente texto)",
                            subtitle = "Atual: ${settings.shortcut2.kind.label} (${settings.shortcut2.displayLabel()})",
                            buttonLabel = "Configurar",
                            onClick = { editingShortcutSlot = ShortcutSlot.SHORTCUT_2 },
                            testTag = "settings_edit_shortcut_2"
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "ATALHO 3 (Barra inferior — somente texto)",
                            subtitle = "Atual: ${settings.shortcut3.kind.label} (${settings.shortcut3.displayLabel()})",
                            buttonLabel = "Configurar",
                            onClick = { editingShortcutSlot = ShortcutSlot.SHORTCUT_3 },
                            testTag = "settings_edit_shortcut_3"
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "ATALHO 4 (Barra inferior — somente texto)",
                            subtitle = "Atual: ${settings.shortcut4.kind.label} (${settings.shortcut4.displayLabel()})",
                            buttonLabel = "Configurar",
                            onClick = { editingShortcutSlot = ShortcutSlot.SHORTCUT_4 },
                            testTag = "settings_edit_shortcut_4"
                        )
                    }
                }

                SettingsCategory.SYSTEM -> {
                    item {
                        SettingSwitchRow(
                            title = "Inicialização rápida",
                            subtitle = "Abre a Home imediatamente e indexa mídia em segundo plano",
                            checked = settings.fastStartup,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(fastStartup = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Iniciar launcher automaticamente",
                            subtitle = "Executa ao concluir boot da central automotiva",
                            checked = settings.autoStartOnBoot,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(autoStartOnBoot = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Manter tela ativa",
                            subtitle = "Impede bloqueio automático de tela durante condução",
                            checked = settings.keepScreenOn,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(keepScreenOn = v) } }
                        )
                    }
                    item {
                        SettingSwitchRow(
                            title = "Orientação horizontal fixa (Landscape)",
                            subtitle = "Bloqueia rotação vertical acidental em centrais 2DIN",
                            checked = settings.lockLandscape,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(lockLandscape = v) } }
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Diagnóstico & Logs rotativos",
                            subtitle = "Eventos registrados: ${diagnosticLogs.size} • Recuperações: $recoveryCount",
                            buttonLabel = "Visualizar",
                            onClick = { showDiagnosticsDialog = true }
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Exportar logs",
                            subtitle = "Compartilha o arquivo de diagnóstico offline da central",
                            buttonLabel = "Exportar",
                            onClick = {
                                val text = onExportLogsText()
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Cruze Launcher Logs")
                                    putExtra(Intent.EXTRA_TEXT, text)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(share, "Exportar Logs"))
                                }
                            }
                        )
                    }
                    item {
                        AppUpdateSettingsSection(
                            repoSlug = settings.updateRepoSlug,
                            currentVersionName = currentAppVersionName,
                            currentVersionCode = currentAppVersionCode,
                            updateState = appUpdateState,
                            onRepoSlugChanged = { slug ->
                                onUpdateSettings { it.copy(updateRepoSlug = slug) }
                            },
                            onCheckForUpdate = onCheckForAppUpdate,
                            onDownloadAndInstall = onDownloadAndInstallUpdate,
                            onInstallPending = onInstallPendingUpdate,
                            onOpenInstallPermission = onOpenInstallPermissionSettings,
                            onCancelDownload = onCancelAppUpdateDownload,
                            onDismissState = onDismissAppUpdateState
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Versão do sistema",
                            subtitle = "Cruze Launcher v$currentAppVersionName ($currentAppVersionCode) • Compatível com Android 6.0+ (API 23)",
                            buttonLabel = "Info",
                            onClick = { showDiagnosticsDialog = true }
                        )
                    }
                    item {
                        SettingActionRow(
                            title = "Restaurar configurações",
                            subtitle = "Redefine aparência, atalhos e opções para o padrão OEM",
                            buttonLabel = "Restaurar",
                            onClick = { showConfirmReset = true },
                            destructive = true
                        )
                    }
                }
            }
        }
    }

    editingShortcutSlot?.let { slot ->
        ShortcutPickerDialog(
            slot = slot,
            installedApps = installedApps,
            onDismiss = { editingShortcutSlot = null },
            onSelectShortcut = { config ->
                onSaveShortcut(config)
                editingShortcutSlot = null
            }
        )
    }

    if (showDiagnosticsDialog) {
        AlertDialog(
            onDismissRequest = { showDiagnosticsDialog = false },
            containerColor = tokens.surfaceElevated,
            title = { Text("Diagnóstico da Central", color = tokens.textPrimary) },
            text = {
                Column(modifier = Modifier.height(240.dp)) {
                    Text(
                        text = "Recuperações inesperadas registradas: $recoveryCount",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.accentBright
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(diagnosticLogs.takeLast(30).reversed()) { log ->
                            Text(
                                text = "[${log.severity}] ${log.tag}: ${log.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textSecondary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onClearLogs) {
                    Text("Limpar Logs", color = tokens.warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiagnosticsDialog = false }) {
                    Text("Fechar", color = tokens.textPrimary)
                }
            }
        )
    }

    if (showConfirmReset) {
        AlertDialog(
            onDismissRequest = { showConfirmReset = false },
            containerColor = tokens.surfaceElevated,
            title = { Text("Restaurar configurações padrão?", color = tokens.textPrimary) },
            text = {
                Text(
                    "Todas as preferências de aparência, telemetria e atalhos voltarão ao padrão inicial.",
                    color = tokens.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetSettings()
                        showConfirmReset = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.error)
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmReset = false }) {
                    Text("Cancelar", color = tokens.textPrimary)
                }
            }
        )
    }
}

@Composable
private fun ShortcutPickerDialog(
    slot: ShortcutSlot,
    installedApps: List<LauncherAppInfo>,
    onDismiss: () -> Unit,
    onSelectShortcut: (ShortcutConfig) -> Unit
) {
    val tokens = LocalCruzeTokens.current
    val builtInKinds = listOf(
        ShortcutKind.UNASSIGNED,
        ShortcutKind.PLAYER,
        ShortcutKind.LIBRARY,
        ShortcutKind.TELEMETRY,
        ShortcutKind.SETTINGS,
        ShortcutKind.EQUALIZER,
        ShortcutKind.GPS_MAP,
        ShortcutKind.RADIO,
        ShortcutKind.CAMERA,
        ShortcutKind.AUDIO_CONTROL
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surfaceElevated,
        title = { Text("Configurar ${slot.defaultLabel}", color = tokens.textPrimary) },
        text = {
            LazyColumn(
                modifier = Modifier.height(260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(builtInKinds) { kind ->
                    val shortLabel = when (kind) {
                        ShortcutKind.UNASSIGNED -> slot.defaultLabel
                        ShortcutKind.PLAYER -> "PLAYER"
                        ShortcutKind.LIBRARY -> "MÚSICAS"
                        ShortcutKind.TELEMETRY -> "TELEMETRIA"
                        ShortcutKind.SETTINGS -> "AJUSTES"
                        ShortcutKind.EQUALIZER -> "EQ"
                        ShortcutKind.GPS_MAP -> "GPS"
                        ShortcutKind.RADIO -> "RÁDIO"
                        ShortcutKind.CAMERA -> "CÂMERA"
                        ShortcutKind.AUDIO_CONTROL -> "ÁUDIO"
                        ShortcutKind.INSTALLED_APP -> "APP"
                    }
                    OutlinedButton(
                        onClick = {
                            onSelectShortcut(
                                ShortcutConfig(
                                    slot = slot,
                                    kind = kind,
                                    customLabel = shortLabel,
                                    targetPackageName = null
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                    ) {
                        Text(kind.label, color = tokens.textPrimary)
                    }
                }
                if (installedApps.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Aplicativos instalados", style = MaterialTheme.typography.labelLarge, color = tokens.accentBright)
                    }
                    items(installedApps) { app ->
                        OutlinedButton(
                            onClick = {
                                onSelectShortcut(
                                    ShortcutConfig(
                                        slot = slot,
                                        kind = ShortcutKind.INSTALLED_APP,
                                        customLabel = app.label.take(10),
                                        targetPackageName = app.packageName
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                        ) {
                            Text(app.label, color = tokens.textPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = tokens.textSecondary)
            }
        }
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = tokens.backgroundTop,
                checkedTrackColor = tokens.accentBright,
                uncheckedThumbColor = tokens.textSecondary,
                uncheckedTrackColor = tokens.border
            ),
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SettingSliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    steps: Int = 0,
    testTag: String? = null
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = tokens.accentBright,
                activeTrackColor = tokens.accent,
                inactiveTrackColor = tokens.border
            ),
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SettingOptionRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    subtitle: String? = null,
    optionTestTagPrefix: String? = null
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEachIndexed { idx, label ->
                val active = idx == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) tokens.accentGlow else tokens.surfaceElevated)
                        .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(8.dp))
                        .clickable { onSelect(idx) }
                        .padding(horizontal = 8.dp)
                        .then(
                            if (optionTestTagPrefix != null) Modifier.testTag("${optionTestTagPrefix}_$idx")
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) tokens.accentBright else tokens.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingActionRow(
    title: String,
    subtitle: String,
    buttonLabel: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
    testTag: String? = null
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
        }
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
        ) {
            Text(
                text = buttonLabel,
                color = if (destructive) tokens.error else tokens.accentBright
            )
        }
    }
}

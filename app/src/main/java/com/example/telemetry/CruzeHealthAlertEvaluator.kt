package com.example.telemetry

import com.example.models.LauncherSettings
import com.example.models.SensorHealthState
import com.example.models.TelemetrySnapshot
import java.util.Locale
import kotlin.math.abs

enum class AlertSeverity(val rank: Int) {
    WARNING(1),
    CRITICAL(2)
}

enum class VehicleAlertTarget {
    TELEMETRY,
    FUEL
}

enum class VehicleAlertType {
    MIL_ON,
    COOLANT_OVERHEAT,
    COOLANT_COLD_THERMOSTAT,
    OIL_OVERHEAT,
    FUEL_LOW,
    BATTERY_VOLTAGE_LOW,
    BATTERY_VOLTAGE_HIGH,
    FUEL_TRIM_OUT_OF_RANGE,
    INTAKE_AIR_HOT,
    RPM_HIGH
}

data class VehicleHealthAlert(
    val type: VehicleAlertType,
    val severity: AlertSeverity,
    val title: String,
    val valueLabel: String,
    val message: String,
    val target: VehicleAlertTarget,
    val priority: Int
)

/**
 * Preferências de filtragem e limiares aplicadas pelo motor de alertas da Home.
 * Calibração padrão do Chevrolet Cruze 1.8 Ecotec (2012–2016):
 * - Combustível: atenção <= 10%, crítico <= 5%.
 * - Bateria: apenas queda crítica com motor ligado (< 11,8 V) após leituras consecutivas.
 * - Códigos DTC pendentes são ocultados definitivamente da tela Home.
 */
data class AlertPreferences(
    val alertsEnabled: Boolean = true,
    val fuelWarningPercent: Int = LauncherSettings.DEFAULT_FUEL_ALERT_WARNING_PERCENT,
    val fuelCriticalPercent: Int = LauncherSettings.DEFAULT_FUEL_ALERT_CRITICAL_PERCENT,
    val milEnabled: Boolean = true,
    val batteryCriticalRunningEnabled: Boolean = true,
    val batteryOffEnabled: Boolean = false,
    val batteryHighEnabled: Boolean = false,
    val coolantEnabled: Boolean = true,
    val coldThermostatEnabled: Boolean = true,
    val oilEnabled: Boolean = true,
    val fuelTrimEnabled: Boolean = true,
    val intakeHotEnabled: Boolean = true,
    val rpmHighEnabled: Boolean = true
) {
    companion object {
        fun fromSettings(settings: LauncherSettings): AlertPreferences = AlertPreferences(
            alertsEnabled = settings.alertsEnabled,
            fuelWarningPercent = settings.fuelAlertWarningPercent
                .coerceIn(LauncherSettings.MIN_FUEL_WARNING_PERCENT, LauncherSettings.MAX_FUEL_WARNING_PERCENT),
            fuelCriticalPercent = settings.fuelAlertCriticalPercent
                .coerceIn(
                    LauncherSettings.MIN_FUEL_CRITICAL_PERCENT,
                    (settings.fuelAlertWarningPercent - 1).coerceAtLeast(LauncherSettings.MIN_FUEL_CRITICAL_PERCENT)
                ),
            milEnabled = settings.alertMilEnabled,
            batteryCriticalRunningEnabled = settings.alertBatteryCriticalRunningEnabled,
            batteryOffEnabled = settings.alertBatteryOffEnabled,
            batteryHighEnabled = settings.alertBatteryHighEnabled,
            coolantEnabled = settings.alertCoolantEnabled,
            coldThermostatEnabled = settings.alertColdThermostatEnabled,
            oilEnabled = settings.alertOilEnabled,
            fuelTrimEnabled = settings.alertFuelTrimEnabled,
            intakeHotEnabled = settings.alertIntakeHotEnabled,
            rpmHighEnabled = settings.alertRpmHighEnabled
        )
    }
}

/**
 * Avaliador determinístico com histerese calibrado para o Chevrolet Cruze 1.8 Ecotec (2012–2016).
 *
 * Faixas de referência do motor 1.8 Ecotec (LUW / 2H0):
 * - Termostato mapeado abre em ~105 °C; ventoinha baixa atua entre 106–108 °C (normal).
 * - Controle regulado de tensão (RVC) da GM pode baixar até ~12,8 V com bateria cheia.
 * - Códigos DTC pendentes nunca são exibidos na Home; apenas luz MIL se habilitada.
 */
class CruzeHealthAlertManager {

    private val lock = Any()
    private val activeByType = LinkedHashMap<VehicleAlertType, VehicleHealthAlert>()
    private val dismissedSeverityByType = HashMap<VehicleAlertType, AlertSeverity>()
    private var lastSnapshot: TelemetrySnapshot? = null
    private var lastPreferences: AlertPreferences = AlertPreferences()

    // Confirmação por leituras consecutivas para evitar falsos alarmes de bateria/alternador
    private var consecutiveLowVoltageRunCount = 0
    private var consecutiveLowVoltageOffCount = 0
    private var consecutiveHighVoltageCount = 0

    fun evaluate(
        snapshot: TelemetrySnapshot,
        preferences: AlertPreferences = lastPreferences
    ): List<VehicleHealthAlert> = synchronized(lock) {
        lastSnapshot = snapshot
        lastPreferences = preferences

        if (!preferences.alertsEnabled) {
            activeByType.clear()
            resetVoltageCountersLocked()
            return emptyList()
        }

        if (snapshot.healthState != SensorHealthState.CONNECTED) {
            resetVoltageCountersLocked()
            return emptyList()
        }

        val nextActive = LinkedHashMap<VehicleAlertType, VehicleHealthAlert>()

        fun updateAlert(type: VehicleAlertType, alert: VehicleHealthAlert?) {
            if (alert != null) {
                nextActive[type] = alert
            } else {
                // Ao normalizar de fato, remove o silenciamento para alertar caso volte a ocorrer
                dismissedSeverityByType.remove(type)
            }
        }

        updateAlert(VehicleAlertType.MIL_ON, if (preferences.milEnabled) evaluateMil(snapshot) else null)
        updateAlert(
            VehicleAlertType.COOLANT_OVERHEAT,
            if (preferences.coolantEnabled) evaluateCoolantOverheat(snapshot) else null
        )
        updateAlert(
            VehicleAlertType.COOLANT_COLD_THERMOSTAT,
            if (preferences.coldThermostatEnabled) evaluateColdThermostat(snapshot) else null
        )
        updateAlert(
            VehicleAlertType.OIL_OVERHEAT,
            if (preferences.oilEnabled) evaluateOilTemp(snapshot) else null
        )
        updateAlert(VehicleAlertType.FUEL_LOW, evaluateFuelLevel(snapshot, preferences))
        updateAlert(VehicleAlertType.BATTERY_VOLTAGE_LOW, evaluateVoltageLow(snapshot, preferences))
        updateAlert(
            VehicleAlertType.BATTERY_VOLTAGE_HIGH,
            if (preferences.batteryHighEnabled) evaluateVoltageHigh(snapshot) else {
                consecutiveHighVoltageCount = 0
                null
            }
        )
        updateAlert(
            VehicleAlertType.FUEL_TRIM_OUT_OF_RANGE,
            if (preferences.fuelTrimEnabled) evaluateFuelTrim(snapshot) else null
        )
        updateAlert(
            VehicleAlertType.INTAKE_AIR_HOT,
            if (preferences.intakeHotEnabled) evaluateIntakeTemp(snapshot) else null
        )
        updateAlert(
            VehicleAlertType.RPM_HIGH,
            if (preferences.rpmHighEnabled) evaluateRpm(snapshot) else null
        )

        activeByType.clear()
        activeByType.putAll(nextActive)

        return buildVisibleListLocked()
    }

    fun updatePreferences(preferences: AlertPreferences): List<VehicleHealthAlert> {
        val snap = synchronized(lock) { lastSnapshot }
        return if (snap != null) {
            evaluate(snap, preferences)
        } else {
            synchronized(lock) {
                lastPreferences = preferences
                emptyList()
            }
        }
    }

    fun dismiss(type: VehicleAlertType): List<VehicleHealthAlert> = synchronized(lock) {
        val current = activeByType[type]
        if (current != null) {
            dismissedSeverityByType[type] = current.severity
        }
        return buildVisibleListLocked()
    }

    fun clearDismissed(): List<VehicleHealthAlert> = synchronized(lock) {
        dismissedSeverityByType.clear()
        val snap = lastSnapshot ?: return emptyList()
        return if (snap.healthState == SensorHealthState.CONNECTED && lastPreferences.alertsEnabled) {
            buildVisibleListLocked()
        } else {
            emptyList()
        }
    }

    fun reset() = synchronized(lock) {
        activeByType.clear()
        dismissedSeverityByType.clear()
        resetVoltageCountersLocked()
    }

    private fun resetVoltageCountersLocked() {
        consecutiveLowVoltageRunCount = 0
        consecutiveLowVoltageOffCount = 0
        consecutiveHighVoltageCount = 0
    }

    private fun buildVisibleListLocked(): List<VehicleHealthAlert> {
        return activeByType.values
            .filter { alert ->
                val dismissedSeverity = dismissedSeverityByType[alert.type]
                dismissedSeverity == null || alert.severity.rank > dismissedSeverity.rank
            }
            .sortedWith(
                compareByDescending<VehicleHealthAlert> { it.severity.rank }
                    .thenByDescending { it.priority }
            )
    }

    private fun evaluateMil(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        if (snapshot.milOn != true) return null
        return VehicleHealthAlert(
            type = VehicleAlertType.MIL_ON,
            severity = AlertSeverity.CRITICAL,
            title = "Luz de injeção acesa",
            valueLabel = "MIL ON",
            message = "Falha ativa registrada na injeção eletrônica",
            target = VehicleAlertTarget.TELEMETRY,
            priority = 100
        )
    }

    private fun evaluateCoolantOverheat(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        val temp = snapshot.coolantTempCelsius ?: return activeByType[VehicleAlertType.COOLANT_OVERHEAT]
        val prev = activeByType[VehicleAlertType.COOLANT_OVERHEAT]
        val severity = when {
            temp >= COOLANT_CRITICAL_C -> AlertSeverity.CRITICAL
            prev?.severity == AlertSeverity.CRITICAL && temp >= COOLANT_CRITICAL_CLEAR_C -> AlertSeverity.CRITICAL
            temp >= COOLANT_WARNING_C -> AlertSeverity.WARNING
            prev != null && temp >= COOLANT_WARNING_CLEAR_C -> AlertSeverity.WARNING
            else -> null
        } ?: return null

        return if (severity == AlertSeverity.CRITICAL) {
            VehicleHealthAlert(
                type = VehicleAlertType.COOLANT_OVERHEAT,
                severity = AlertSeverity.CRITICAL,
                title = "Superaquecimento do motor",
                valueLabel = "$temp °C",
                message = "Pare o veículo em local seguro e desligue o ar",
                target = VehicleAlertTarget.TELEMETRY,
                priority = 98
            )
        } else {
            VehicleHealthAlert(
                type = VehicleAlertType.COOLANT_OVERHEAT,
                severity = AlertSeverity.WARNING,
                title = "Temperatura do motor alta",
                valueLabel = "$temp °C",
                message = "Acima da faixa normal do Cruze 1.8 — acompanhe",
                target = VehicleAlertTarget.TELEMETRY,
                priority = 80
            )
        }
    }

    private fun evaluateColdThermostat(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        val temp = snapshot.coolantTempCelsius ?: return activeByType[VehicleAlertType.COOLANT_COLD_THERMOSTAT]
        val runTime = snapshot.engineRunTimeSeconds ?: return activeByType[VehicleAlertType.COOLANT_COLD_THERMOSTAT]
        val speed = snapshot.speedKmh ?: 0f
        val prev = activeByType[VehicleAlertType.COOLANT_COLD_THERMOSTAT]

        val isCold = when {
            runTime >= THERMOSTAT_MIN_RUNTIME_SEC && speed >= 20f && temp < THERMOSTAT_COLD_C -> true
            prev != null && temp < THERMOSTAT_COLD_CLEAR_C -> true
            else -> false
        }
        if (!isCold) return null

        return VehicleHealthAlert(
            type = VehicleAlertType.COOLANT_COLD_THERMOSTAT,
            severity = AlertSeverity.WARNING,
            title = "Motor abaixo da temperatura",
            valueLabel = "$temp °C",
            message = "Possível termostato travado aberto (P0128)",
            target = VehicleAlertTarget.TELEMETRY,
            priority = 58
        )
    }

    private fun evaluateOilTemp(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        val temp = snapshot.engineOilTempCelsius ?: return activeByType[VehicleAlertType.OIL_OVERHEAT]
        val prev = activeByType[VehicleAlertType.OIL_OVERHEAT]
        val severity = when {
            temp >= OIL_CRITICAL_C -> AlertSeverity.CRITICAL
            prev?.severity == AlertSeverity.CRITICAL && temp >= OIL_CRITICAL_CLEAR_C -> AlertSeverity.CRITICAL
            temp >= OIL_WARNING_C -> AlertSeverity.WARNING
            prev != null && temp >= OIL_WARNING_CLEAR_C -> AlertSeverity.WARNING
            else -> null
        } ?: return null

        return VehicleHealthAlert(
            type = VehicleAlertType.OIL_OVERHEAT,
            severity = severity,
            title = if (severity == AlertSeverity.CRITICAL) "Óleo do motor crítico" else "Óleo do motor quente",
            valueLabel = "$temp °C",
            message = if (severity == AlertSeverity.CRITICAL) {
                "Reduza a rotação imediatamente e pare se persistir"
            } else {
                "Evite rotações elevadas até estabilizar"
            },
            target = VehicleAlertTarget.TELEMETRY,
            priority = if (severity == AlertSeverity.CRITICAL) 88 else 70
        )
    }

    private fun evaluateFuelLevel(
        snapshot: TelemetrySnapshot,
        preferences: AlertPreferences
    ): VehicleHealthAlert? {
        val level = snapshot.fuelLevelPercent ?: return activeByType[VehicleAlertType.FUEL_LOW]
        val prev = activeByType[VehicleAlertType.FUEL_LOW]

        val warnPct = preferences.fuelWarningPercent.toFloat()
        val critPct = preferences.fuelCriticalPercent.toFloat().coerceAtMost(warnPct - 1f)
        val warnClearPct = warnPct + FUEL_WARNING_HYSTERESIS_PCT
        val critClearPct = critPct + FUEL_CRITICAL_HYSTERESIS_PCT

        val severity = when {
            level <= critPct -> AlertSeverity.CRITICAL
            prev?.severity == AlertSeverity.CRITICAL && level <= critClearPct -> AlertSeverity.CRITICAL
            level <= warnPct -> AlertSeverity.WARNING
            prev != null && level <= warnClearPct -> AlertSeverity.WARNING
            else -> null
        } ?: return null

        val pctLabel = "${level.toInt().coerceIn(0, 100)}%"
        return if (severity == AlertSeverity.CRITICAL) {
            VehicleHealthAlert(
                type = VehicleAlertType.FUEL_LOW,
                severity = AlertSeverity.CRITICAL,
                title = "Reserva crítica de combustível",
                valueLabel = pctLabel,
                message = "Nível crítico (≤ ${critPct.toInt()}%) — abasteça imediatamente",
                target = VehicleAlertTarget.FUEL,
                priority = 94
            )
        } else {
            VehicleHealthAlert(
                type = VehicleAlertType.FUEL_LOW,
                severity = AlertSeverity.WARNING,
                title = "Combustível baixo",
                valueLabel = pctLabel,
                message = "Nível abaixo de ${warnPct.toInt()}% — planeje abastecer",
                target = VehicleAlertTarget.FUEL,
                priority = 76
            )
        }
    }

    private fun evaluateVoltageLow(
        snapshot: TelemetrySnapshot,
        preferences: AlertPreferences
    ): VehicleHealthAlert? {
        val voltage = snapshot.controlModuleVoltage ?: snapshot.batteryVoltage
            ?: return activeByType[VehicleAlertType.BATTERY_VOLTAGE_LOW]
        val engineRunning = (snapshot.engineRpm ?: 0f) >= ENGINE_RUNNING_RPM
        val prev = activeByType[VehicleAlertType.BATTERY_VOLTAGE_LOW]

        if (engineRunning) {
            consecutiveLowVoltageOffCount = 0
            if (!preferences.batteryCriticalRunningEnabled) {
                consecutiveLowVoltageRunCount = 0
                return null
            }
            val belowCritical = voltage < VOLT_RUN_LOW_CRITICAL
            val stillActive = prev?.severity == AlertSeverity.CRITICAL && voltage < VOLT_RUN_LOW_CRITICAL + VOLT_CLEAR_MARGIN
            if (belowCritical) {
                consecutiveLowVoltageRunCount++
            } else if (!stillActive) {
                consecutiveLowVoltageRunCount = 0
            }

            val confirmed = (prev != null && stillActive) || consecutiveLowVoltageRunCount >= BATTERY_CONSECUTIVE_SAMPLES_REQUIRED
            if (!confirmed) return null

            val label = String.format(Locale.US, "%.1f V", voltage)
            return VehicleHealthAlert(
                type = VehicleAlertType.BATTERY_VOLTAGE_LOW,
                severity = AlertSeverity.CRITICAL,
                title = "Falha crítica de carga",
                valueLabel = label,
                message = "Tensão muito baixa com motor ligado — verifique alternador",
                target = VehicleAlertTarget.TELEMETRY,
                priority = 92
            )
        } else {
            consecutiveLowVoltageRunCount = 0
            if (!preferences.batteryOffEnabled) {
                consecutiveLowVoltageOffCount = 0
                return null
            }
            val severityCandidate = when {
                voltage < VOLT_OFF_LOW_CRITICAL -> AlertSeverity.CRITICAL
                prev?.severity == AlertSeverity.CRITICAL && voltage < VOLT_OFF_LOW_CRITICAL + VOLT_CLEAR_MARGIN -> AlertSeverity.CRITICAL
                voltage < VOLT_OFF_LOW_WARNING -> AlertSeverity.WARNING
                prev != null && voltage < VOLT_OFF_LOW_WARNING + VOLT_CLEAR_MARGIN -> AlertSeverity.WARNING
                else -> null
            }
            if (severityCandidate == null) {
                consecutiveLowVoltageOffCount = 0
                return null
            }
            consecutiveLowVoltageOffCount++
            val confirmed = prev != null || consecutiveLowVoltageOffCount >= BATTERY_CONSECUTIVE_SAMPLES_REQUIRED
            if (!confirmed) return null

            val label = String.format(Locale.US, "%.1f V", voltage)
            return VehicleHealthAlert(
                type = VehicleAlertType.BATTERY_VOLTAGE_LOW,
                severity = severityCandidate,
                title = "Bateria baixa (motor desligado)",
                valueLabel = label,
                message = "Evite manter acessórios ligados sem dar partida",
                target = VehicleAlertTarget.TELEMETRY,
                priority = if (severityCandidate == AlertSeverity.CRITICAL) 82 else 64
            )
        }
    }

    private fun evaluateVoltageHigh(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        val voltage = snapshot.controlModuleVoltage ?: snapshot.batteryVoltage
            ?: return activeByType[VehicleAlertType.BATTERY_VOLTAGE_HIGH]
        val prev = activeByType[VehicleAlertType.BATTERY_VOLTAGE_HIGH]

        val aboveHigh = voltage > VOLT_HIGH_CRITICAL
        val stillActive = prev != null && voltage > VOLT_HIGH_CRITICAL - VOLT_CLEAR_MARGIN
        if (aboveHigh) {
            consecutiveHighVoltageCount++
        } else if (!stillActive) {
            consecutiveHighVoltageCount = 0
        }

        val confirmed = (prev != null && stillActive) || consecutiveHighVoltageCount >= BATTERY_CONSECUTIVE_SAMPLES_REQUIRED
        if (!confirmed) return null

        val label = String.format(Locale.US, "%.1f V", voltage)
        return VehicleHealthAlert(
            type = VehicleAlertType.BATTERY_VOLTAGE_HIGH,
            severity = AlertSeverity.CRITICAL,
            title = "Sobretensão elétrica",
            valueLabel = label,
            message = "Possível falha no regulador do alternador",
            target = VehicleAlertTarget.TELEMETRY,
            priority = 90
        )
    }

    private fun evaluateFuelTrim(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        val ltft = snapshot.longTermFuelTrimPercent ?: return activeByType[VehicleAlertType.FUEL_TRIM_OUT_OF_RANGE]
        val stft = snapshot.shortTermFuelTrimPercent ?: 0f
        val coolant = snapshot.coolantTempCelsius
        val isWarm = coolant == null || coolant >= 80
        val prev = activeByType[VehicleAlertType.FUEL_TRIM_OUT_OF_RANGE]

        val combined = ltft + stft
        val outOfRange = when {
            abs(ltft) >= LTFT_WARNING_PERCENT -> true
            isWarm && abs(combined) >= COMBINED_TRIM_WARNING_PERCENT -> true
            prev != null && abs(ltft) >= LTFT_CLEAR_PERCENT -> true
            else -> false
        }
        if (!outOfRange) return null

        val lean = ltft >= 0f
        val sign = if (ltft >= 0f) "+" else ""
        val valueLabel = "LTFT $sign${ltft.toInt()}%"
        val message = if (lean) {
            "Mistura pobre — verifique entrada falsa de ar / PCV"
        } else {
            "Mistura rica — verifique injetores ou sensores"
        }
        return VehicleHealthAlert(
            type = VehicleAlertType.FUEL_TRIM_OUT_OF_RANGE,
            severity = AlertSeverity.WARNING,
            title = "Ajuste de mistura alterado",
            valueLabel = valueLabel,
            message = message,
            target = VehicleAlertTarget.FUEL,
            priority = 62
        )
    }

    private fun evaluateIntakeTemp(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        val iat = snapshot.intakeAirTempCelsius ?: return activeByType[VehicleAlertType.INTAKE_AIR_HOT]
        val speed = snapshot.speedKmh ?: 0f
        val prev = activeByType[VehicleAlertType.INTAKE_AIR_HOT]

        val isHot = when {
            speed >= 30f && iat >= IAT_WARNING_C -> true
            prev != null && iat >= IAT_CLEAR_C -> true
            else -> false
        }
        if (!isHot) return null

        return VehicleHealthAlert(
            type = VehicleAlertType.INTAKE_AIR_HOT,
            severity = AlertSeverity.WARNING,
            title = "Ar de admissão muito quente",
            valueLabel = "$iat °C",
            message = "Pode reduzir o rendimento do motor em carga",
            target = VehicleAlertTarget.TELEMETRY,
            priority = 52
        )
    }

    private fun evaluateRpm(snapshot: TelemetrySnapshot): VehicleHealthAlert? {
        val rpm = snapshot.engineRpm ?: return activeByType[VehicleAlertType.RPM_HIGH]
        val prev = activeByType[VehicleAlertType.RPM_HIGH]
        val isHigh = when {
            rpm >= RPM_WARNING -> true
            prev != null && rpm >= RPM_CLEAR -> true
            else -> false
        }
        if (!isHigh) return null

        return VehicleHealthAlert(
            type = VehicleAlertType.RPM_HIGH,
            severity = AlertSeverity.WARNING,
            title = "Rotação muito elevada",
            valueLabel = "${rpm.toInt()} rpm",
            message = "Próximo da faixa de corte do motor 1.8",
            target = VehicleAlertTarget.TELEMETRY,
            priority = 50
        )
    }

    companion object {
        // Cruze 1.8 Ecotec (2012–2016) — termostato mapeado abre em ~105 °C e ventoinha baixa em 106–108 °C
        const val COOLANT_WARNING_C = 110
        const val COOLANT_WARNING_CLEAR_C = 107
        const val COOLANT_CRITICAL_C = 115
        const val COOLANT_CRITICAL_CLEAR_C = 112

        const val THERMOSTAT_COLD_C = 82
        const val THERMOSTAT_COLD_CLEAR_C = 85
        const val THERMOSTAT_MIN_RUNTIME_SEC = 600

        const val OIL_WARNING_C = 120
        const val OIL_WARNING_CLEAR_C = 117
        const val OIL_CRITICAL_C = 130
        const val OIL_CRITICAL_CLEAR_C = 126

        // Margens de histerese para combustível (padrão agora vem de AlertPreferences: 10% / 5%)
        const val FUEL_WARNING_HYSTERESIS_PCT = 3f
        const val FUEL_CRITICAL_HYSTERESIS_PCT = 2f

        // Tensão elétrica restrita: confirmação consecutiva evita alertas de partida ou oscilações rápidas
        const val ENGINE_RUNNING_RPM = 500f
        const val BATTERY_CONSECUTIVE_SAMPLES_REQUIRED = 3
        const val VOLT_RUN_LOW_CRITICAL = 11.8f
        const val VOLT_OFF_LOW_WARNING = 11.8f
        const val VOLT_OFF_LOW_CRITICAL = 11.5f
        const val VOLT_HIGH_CRITICAL = 15.2f
        const val VOLT_CLEAR_MARGIN = 0.3f

        // Mistura (LTFT elevado é comum quando o diafragma PCV rompe no Cruze 1.8)
        const val LTFT_WARNING_PERCENT = 15f
        const val LTFT_CLEAR_PERCENT = 12f
        const val COMBINED_TRIM_WARNING_PERCENT = 20f

        const val IAT_WARNING_C = 65
        const val IAT_CLEAR_C = 60

        const val RPM_WARNING = 6200f
        const val RPM_CLEAR = 5800f
    }
}

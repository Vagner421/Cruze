package com.example.telemetry

import android.content.Context
import com.example.diagnostics.DiagnosticLogger
import com.example.models.LauncherSettings
import com.example.models.ObdConnectionDiagnostics
import com.example.models.ResourceState
import com.example.models.SensorHealthState
import com.example.models.SpeedDataOrigin
import com.example.models.TelemetrySnapshot
import com.example.models.TelemetrySourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

class TelemetryRepository(
    context: Context,
    private val logger: DiagnosticLogger,
    private val onTelemetrySample: (TelemetrySnapshot) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val obdAdapter = Obd2BluetoothAdapter(context, logger)
    private val canAdapter = CanBusTelemetryAdapter(logger)
    private val mcuAdapter = VendorMcuTelemetryAdapter(logger)
    private val broadcastAdapter = BroadcastTelemetryAdapter(context, logger)
    private val gpsSpeedProvider = GpsSpeedProvider(context, logger)

    private var activeSource: TelemetryDataSource? = null
    private var collectorJob: Job? = null
    private var currentSettings: LauncherSettings = LauncherSettings()

    private val _snapshot = MutableStateFlow(TelemetrySnapshot())
    val snapshot: StateFlow<TelemetrySnapshot> = _snapshot.asStateFlow()

    private val _telemetryState = MutableStateFlow<ResourceState<TelemetrySnapshot>>(ResourceState.Unavailable("Sem dados"))
    val telemetryState: StateFlow<ResourceState<TelemetrySnapshot>> = _telemetryState.asStateFlow()

    val obdDiagnostics: StateFlow<ObdConnectionDiagnostics> = obdAdapter.diagnostics

    init {
        // Inicia imediatamente a conexão com o adaptador OBD-II (00:1D:A5:68:98:8C) e fallback GPS na inicialização da launcher
        bindAdapter(currentSettings)
    }

    fun applySettings(settings: LauncherSettings) {
        val sourceChanged = currentSettings.telemetrySource != settings.telemetrySource
        val macChanged = currentSettings.obdBluetoothMac != settings.obdBluetoothMac
        val gpsChanged = currentSettings.useGpsSpeedFallback != settings.useGpsSpeedFallback
        currentSettings = settings

        if (macChanged) {
            obdAdapter.updateTargetMac(settings.obdBluetoothMac)
        }
        if (gpsChanged) {
            if (settings.useGpsSpeedFallback) gpsSpeedProvider.start() else gpsSpeedProvider.stop()
        }
        if (activeSource == null || sourceChanged) {
            bindAdapter(settings)
        }
    }

    fun onPermissionsUpdated() {
        logger.info("TelemetryRepo", "Permissões atualizadas: revalidando OBD-II e GPS.")
        obdAdapter.refreshDiagnosticsSnapshot()
        if (currentSettings.useGpsSpeedFallback) {
            gpsSpeedProvider.start()
        }
        if (currentSettings.telemetrySource == TelemetrySourceType.REAL_OBD2) {
            obdAdapter.triggerImmediateReconnect()
        } else {
            bindAdapter(currentSettings)
        }
    }

    fun ensureAutoConnectActive() {
        obdAdapter.setBackgroundMode(false)
        obdAdapter.refreshDiagnosticsSnapshot()
        if (currentSettings.useGpsSpeedFallback) {
            gpsSpeedProvider.start()
        }
        if (currentSettings.telemetrySource == TelemetrySourceType.REAL_OBD2 &&
            _snapshot.value.healthState != SensorHealthState.CONNECTED
        ) {
            obdAdapter.triggerImmediateReconnect()
        }
    }

    fun setAppInBackground(inBackground: Boolean) {
        obdAdapter.setBackgroundMode(inBackground)
    }

    fun refreshDiagnostics() {
        obdAdapter.refreshDiagnosticsSnapshot()
    }

    fun refreshSensorConnection() {
        logger.info("TelemetryRepo", "Forçando reconexão direta OBD-II (${currentSettings.obdBluetoothMac})...")
        _telemetryState.value = ResourceState.Recovering("Reconectando...")
        obdAdapter.refreshDiagnosticsSnapshot()
        if (currentSettings.telemetrySource == TelemetrySourceType.REAL_OBD2) {
            obdAdapter.triggerImmediateReconnect()
        } else {
            bindAdapter(currentSettings)
        }
    }

    private fun bindAdapter(settings: LauncherSettings) {
        collectorJob?.cancel()
        activeSource?.stop()

        if (settings.useGpsSpeedFallback) {
            gpsSpeedProvider.start()
        } else {
            gpsSpeedProvider.stop()
        }

        val source = when (settings.telemetrySource) {
            TelemetrySourceType.REAL_OBD2 -> obdAdapter
            TelemetrySourceType.REAL_CAN_BUS -> canAdapter
            TelemetrySourceType.REAL_VENDOR_MCU -> mcuAdapter
            TelemetrySourceType.REAL_BROADCAST -> broadcastAdapter
        }

        activeSource = source
        source.start()

        collectorJob = scope.launch {
            combine(source.snapshots, gpsSpeedProvider.gpsSpeedKmh) { sensorSnap, gpsSpeed ->
                mergeSensorWithGpsFallback(sensorSnap, gpsSpeed, currentSettings)
            }.conflate().collect { merged ->
                _snapshot.value = merged
                onTelemetrySample(merged)
                _telemetryState.value = when (merged.healthState) {
                    SensorHealthState.CONNECTED,
                    SensorHealthState.GPS_FALLBACK -> ResourceState.Ready(merged)
                    SensorHealthState.CONNECTING,
                    SensorHealthState.RECOVERING -> ResourceState.Recovering(
                        merged.diagnosticMessage ?: "Conectando..."
                    )
                    SensorHealthState.UNAVAILABLE -> ResourceState.Unavailable(
                        merged.diagnosticMessage ?: "Sem dados"
                    )
                    SensorHealthState.ERROR -> ResourceState.Error(
                        merged.diagnosticMessage ?: "Falha de sensor"
                    )
                }
            }
        }
    }

    fun stop() {
        collectorJob?.cancel()
        activeSource?.stop()
        gpsSpeedProvider.stop()
    }

    companion object {
        /**
         * Regra de prioridade:
         * 1. Quando o OBD-II (ou outro sensor real) está conectado com dados reais, usa os dados reais.
         * 2. Enquanto o OBD-II não concluiu conexão, usa velocidade via GPS (se disponível e habilitada).
         * 3. Sem dados reais nem GPS, mantém valores nulos (não mostra nada inventado).
         */
        fun mergeSensorWithGpsFallback(
            sensorSnap: TelemetrySnapshot,
            gpsSpeedKmh: Float?,
            settings: LauncherSettings
        ): TelemetrySnapshot {
            val isSensorConnected = sensorSnap.healthState == SensorHealthState.CONNECTED
            val effectiveSpeed = when {
                isSensorConnected && sensorSnap.speedKmh != null ->
                    sensorSnap.speedKmh * settings.speedCalibrationFactor
                !isSensorConnected && settings.useGpsSpeedFallback && gpsSpeedKmh != null ->
                    gpsSpeedKmh * settings.speedCalibrationFactor
                else -> null
            }

            val origin = when {
                isSensorConnected && sensorSnap.speedKmh != null -> sensorSnap.speedOrigin
                !isSensorConnected && settings.useGpsSpeedFallback && gpsSpeedKmh != null -> SpeedDataOrigin.GPS
                else -> SpeedDataOrigin.NONE
            }

            val health = when {
                isSensorConnected -> SensorHealthState.CONNECTED
                origin == SpeedDataOrigin.GPS -> SensorHealthState.GPS_FALLBACK
                else -> sensorSnap.healthState
            }

            val message = when {
                isSensorConnected -> sensorSnap.diagnosticMessage
                origin == SpeedDataOrigin.GPS -> "Velocidade via GPS • Conectando OBD-II (${settings.obdBluetoothMac})"
                else -> sensorSnap.diagnosticMessage
            }

            return sensorSnap.copy(
                speedKmh = effectiveSpeed,
                speedOrigin = origin,
                engineRpm = sensorSnap.engineRpm?.let { it * settings.rpmCalibrationFactor },
                healthState = health,
                diagnosticMessage = message
            )
        }
    }
}

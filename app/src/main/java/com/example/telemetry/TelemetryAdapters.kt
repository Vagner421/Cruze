package com.example.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.diagnostics.DiagnosticLogger
import com.example.models.BondedBluetoothDeviceInfo
import com.example.models.LauncherSettings
import com.example.models.ObdConnectionDiagnostics
import com.example.models.ObdConnectionStage
import com.example.models.ObdErrorCode
import com.example.models.SensorHealthState
import com.example.models.SpeedDataOrigin
import com.example.models.TelemetrySnapshot
import com.example.models.TelemetrySourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

interface TelemetryDataSource {
    val sourceType: TelemetrySourceType
    val snapshots: Flow<TelemetrySnapshot>
    fun start()
    fun stop()
}

/**
 * Parser determinístico ELM327 para respostas hexadecimais OBD-II (Modo 01) e comandos AT.
 */
object Elm327Parser {

    /**
     * Decodifica os bitmasks de PIDs suportados (0100 -> base 0x01, 0120 -> base 0x21, 0140 -> base 0x41).
     */
    fun parseSupportedPids(raw: String, basePid: Int): Set<Int> {
        val header = "41${basePid.toString(16).padStart(2, '0').uppercase()}"
        val bytes = extractResponseBytes(raw, header) ?: return emptySet()
        if (bytes.size < 4) return emptySet()
        val result = mutableSetOf<Int>()
        for (byteIndex in 0 until 4) {
            val b = bytes[byteIndex]
            for (bit in 0 until 8) {
                if ((b and (1 shl (7 - bit))) != 0) {
                    val pidNumber = basePid + 1 + (byteIndex * 8) + bit
                    result += pidNumber
                }
            }
        }
        return result
    }

    fun parseEngineLoadPercent(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "4104") ?: return null
        return bytes.firstOrNull()?.let { (it * 100f) / 255f }
    }

    fun parseCoolantTempC(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "4105") ?: return null
        return bytes.firstOrNull()?.minus(40)
    }

    fun parseShortTermFuelTrim(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "4106") ?: return null
        return bytes.firstOrNull()?.let { ((it - 128) * 100f) / 128f }
    }

    fun parseLongTermFuelTrim(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "4107") ?: return null
        return bytes.firstOrNull()?.let { ((it - 128) * 100f) / 128f }
    }

    fun parseMapKpa(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "410B") ?: return null
        return bytes.firstOrNull()
    }

    fun parseEngineRpm(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "410C") ?: return null
        if (bytes.size < 2) return null
        return ((bytes[0] * 256) + bytes[1]) / 4.0f
    }

    fun parseSpeedKmh(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "410D") ?: return null
        return bytes.firstOrNull()?.toFloat()
    }

    fun parseTimingAdvanceDegrees(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "410E") ?: return null
        return bytes.firstOrNull()?.let { (it / 2.0f) - 64.0f }
    }

    fun parseIntakeAirTempC(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "410F") ?: return null
        return bytes.firstOrNull()?.minus(40)
    }

    fun parseMafGramsPerSec(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "4110") ?: return null
        if (bytes.size < 2) return null
        return ((bytes[0] * 256) + bytes[1]) / 100.0f
    }

    fun parseThrottlePercent(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "4111") ?: return null
        return bytes.firstOrNull()?.let { (it * 100f) / 255f }
    }

    fun parseEngineRunTimeSeconds(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "411F") ?: return null
        if (bytes.size < 2) return null
        return (bytes[0] * 256) + bytes[1]
    }

    fun parseDistanceWithMilKm(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "4121") ?: return null
        if (bytes.size < 2) return null
        return (bytes[0] * 256) + bytes[1]
    }

    fun parseFuelLevelPercent(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "412F") ?: return null
        return bytes.firstOrNull()?.let { (it * 100f) / 255f }
    }

    fun parseBarometricPressureKpa(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "4133") ?: return null
        return bytes.firstOrNull()
    }

    fun parseControlModuleVoltage(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "4142") ?: return null
        if (bytes.size < 2) return null
        return ((bytes[0] * 256) + bytes[1]) / 1000.0f
    }

    fun parseAmbientAirTempC(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "4146") ?: return null
        return bytes.firstOrNull()?.minus(40)
    }

    fun parseEngineOilTempC(raw: String): Int? {
        val bytes = extractResponseBytes(raw, "415C") ?: return null
        return bytes.firstOrNull()?.minus(40)
    }

    fun parseEngineFuelRateLitersPerHour(raw: String): Float? {
        val bytes = extractResponseBytes(raw, "415E") ?: return null
        if (bytes.size < 2) return null
        return ((bytes[0] * 256) + bytes[1]) / 20.0f
    }

    /**
     * PID 0101: Byte A bit 7 indica MIL (luz de injeção), bits 0..6 indicam quantidade de DTCs.
     */
    fun parseMilAndDtcCount(raw: String): Pair<Boolean, Int>? {
        val bytes = extractResponseBytes(raw, "4101") ?: return null
        val byteA = bytes.firstOrNull() ?: return null
        val milOn = (byteA and 0x80) != 0
        val dtcCount = byteA and 0x7F
        return milOn to dtcCount
    }

    /**
     * Resposta do comando AT RV (ex: "14.2V" ou "12.6").
     */
    fun parseAtVoltage(raw: String): Float? {
        val match = Regex("""(\d{1,2}\.\d{1,2})\s*V?""", RegexOption.IGNORE_CASE).find(raw)
        return match?.groupValues?.getOrNull(1)?.toFloatOrNull()
    }

    fun computeFuelRateLitersPerHour(mafGramsPerSec: Float?): Float? {
        if (mafGramsPerSec == null || mafGramsPerSec <= 0.05f) return null
        return (mafGramsPerSec * 3600f) / (14.7f * 745f)
    }

    fun computeFuelConsumptionKmPerL(speedKmh: Float?, fuelRateLph: Float?): Float? {
        if (speedKmh == null || fuelRateLph == null) return null
        if (speedKmh < 1.0f || fuelRateLph <= 0.01f) return null
        return (speedKmh / fuelRateLph).coerceIn(0.5f, 99.9f)
    }

    fun isUnsupportedResponse(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return true
        val up = raw.uppercase()
        return up.contains("NO DATA") || up.contains("?") || up.contains("UNABLE")
    }

    private fun extractResponseBytes(raw: String, modePidHex: String): List<Int>? {
        if (isUnsupportedResponse(raw)) return null
        val cleaned = raw
            .replace("\r", "")
            .replace("\n", "")
            .replace(">", "")
            .replace(" ", "")
            .uppercase()
        val idx = cleaned.indexOf(modePidHex)
        if (idx < 0) return null
        val payload = cleaned.substring(idx + modePidHex.length)
        if (payload.length < 2) return null
        val result = mutableListOf<Int>()
        var i = 0
        while (i + 1 < payload.length && result.size < 4) {
            val hexPair = payload.substring(i, i + 2)
            val parsed = hexPair.toIntOrNull(16) ?: break
            result += parsed
            i += 2
        }
        return result.ifEmpty { null }
    }
}

/**
 * Adaptador OBD-II Bluetooth direto sem varredura (sem discovery).
 * Conecta exclusivamente ao endereço MAC configurado (padrão 00:1D:A5:68:98:8C)
 * imediatamente ao iniciar a launcher e lê todos os PIDs suportados pela ECU.
 */
class Obd2BluetoothAdapter(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private var targetMac: String = LauncherSettings.DEFAULT_OBD_MAC
) : TelemetryDataSource {

    override val sourceType = TelemetrySourceType.REAL_OBD2
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectionJob: Job? = null
    private var activeSocket: BluetoothSocket? = null
    private val diagLock = Any()
    private val timeFmtLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    }
    private val forceRetrySignal = AtomicBoolean(false)
    private val bondAttempted = AtomicBoolean(false)
    private val enableAttempted = AtomicBoolean(false)
    private val diagRefreshRunning = AtomicBoolean(false)
    private val connectTaskInFlight = AtomicBoolean(false)
    @Volatile
    private var isBackgroundMode = false
    private var btReceiverRegistered = false
    private val connectExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "cruze-obd-connect").apply { isDaemon = true }
    }

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_ON) {
                        appendDiagEvent("Bluetooth ligado: disparando conexão imediata…")
                        enableAttempted.set(false)
                        forceRetrySignal.set(true)
                        refreshDiagnosticsSnapshot()
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    if (dev?.address.equals(targetMac, ignoreCase = true) && bondState == BluetoothDevice.BOND_BONDED) {
                        appendDiagEvent("Adaptador $targetMac pareado! Reconectando…")
                        forceRetrySignal.set(true)
                        refreshDiagnosticsSnapshot()
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    if (dev?.address.equals(targetMac, ignoreCase = true)) {
                        forceRetrySignal.set(true)
                    }
                }
            }
        }
    }

    private val _snapshots = MutableStateFlow(
        TelemetrySnapshot(
            sourceType = sourceType,
            healthState = SensorHealthState.CONNECTING,
            diagnosticMessage = "Conectando OBD-II ($targetMac)"
        )
    )
    override val snapshots: Flow<TelemetrySnapshot> = _snapshots.asStateFlow()

    private val _diagnostics = MutableStateFlow(
        ObdConnectionDiagnostics(targetMac = targetMac)
    )
    val diagnostics: kotlinx.coroutines.flow.StateFlow<ObdConnectionDiagnostics> = _diagnostics.asStateFlow()

    fun triggerImmediateReconnect() {
        forceRetrySignal.set(true)
        bondAttempted.set(false)
        enableAttempted.set(false)
        if (connectionJob?.isActive != true) {
            start()
        }
    }

    fun setBackgroundMode(inBackground: Boolean) {
        isBackgroundMode = inBackground
    }

    fun updateTargetMac(mac: String) {
        val cleaned = mac.trim().uppercase()
        if (cleaned.isNotBlank() && cleaned != targetMac) {
            targetMac = cleaned
            appendDiagEvent("MAC alvo alterado para $targetMac")
            stop()
            start()
        }
    }

    fun refreshDiagnosticsSnapshot() {
        if (!diagRefreshRunning.compareAndSet(false, true)) return
        scope.launch {
            try {
                refreshDiagnosticsSnapshotNow()
            } finally {
                diagRefreshRunning.set(false)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshDiagnosticsSnapshotNow() {
        val permOk = hasBluetoothPermission()
        val adapter = resolveBluetoothAdapter()
        val btEnabled = adapter?.isEnabled == true
        val bonded = if (permOk && adapter != null) {
            runCatching {
                adapter.bondedDevices.orEmpty().map {
                    BondedBluetoothDeviceInfo(
                        name = it.name?.takeIf { n -> n.isNotBlank() } ?: "Dispositivo Bluetooth",
                        mac = it.address ?: ""
                    )
                }.sortedBy { it.name }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val match = bonded.firstOrNull { it.mac.equals(targetMac, ignoreCase = true) }
        synchronized(diagLock) {
            _diagnostics.value = _diagnostics.value.copy(
                targetMac = targetMac,
                bluetoothPermissionGranted = permOk,
                bluetoothAdapterAvailable = adapter != null,
                bluetoothEnabled = btEnabled,
                isDeviceBonded = match != null,
                bondedDeviceName = match?.name,
                bondedDevices = bonded
            )
        }
    }

    private fun appendDiagEvent(message: String) {
        val stamp = timeFmtLocal.get()!!.format(Date())
        synchronized(diagLock) {
            val updated = (listOf("$stamp • $message") + _diagnostics.value.recentEvents).take(18)
            _diagnostics.value = _diagnostics.value.copy(recentEvents = updated)
        }
    }

    fun hasBluetoothPermission(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH
            ) == PackageManager.PERMISSION_GRANTED
        }
    }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    override fun start() {
        registerBluetoothReceiver()
        if (connectionJob?.isActive == true) return
        connectionJob = scope.launch {
            var consecutiveFailures = 0
            while (isActive) {
                val forced = forceRetrySignal.compareAndSet(true, false)
                if (forced) {
                    consecutiveFailures = 0
                }
                refreshDiagnosticsSnapshotNow()
                val attempt = _diagnostics.value.attemptCount + 1
                synchronized(diagLock) {
                    _diagnostics.value = _diagnostics.value.copy(
                        attemptCount = attempt,
                        lastAttemptTimestampMs = System.currentTimeMillis()
                    )
                }

                if (!hasBluetoothPermission()) {
                    synchronized(diagLock) {
                        _diagnostics.value = _diagnostics.value.copy(
                            stage = ObdConnectionStage.FAILED,
                            lastErrorCode = ObdErrorCode.PERMISSION_MISSING,
                            lastErrorTechnicalDetail = "Permissão BLUETOOTH / BLUETOOTH_CONNECT negada pelo sistema.",
                            recommendedActionTitle = "Autorize a permissão Bluetooth para a launcher",
                            recommendedSteps = listOf(
                                "Toque no botão 'Autorizar Bluetooth' abaixo ou aceite a solicitação automática.",
                                "No Android 12+, permita 'Dispositivos por perto' para o Cruze Launcher.",
                                "Após conceder, a conexão iniciará automaticamente."
                            )
                        )
                    }
                    appendDiagEvent("Tentativa #$attempt aguardando permissão Bluetooth")
                    _snapshots.value = TelemetrySnapshot(
                        sourceType = sourceType,
                        healthState = SensorHealthState.UNAVAILABLE,
                        timestampMs = System.currentTimeMillis(),
                        diagnosticMessage = "Permissão Bluetooth pendente ($targetMac)"
                    )
                    consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(5)
                    waitWithWakeup(computeBackoffMs(consecutiveFailures, isBackgroundMode, minMs = 4000L))
                    continue
                }

                val adapter = resolveBluetoothAdapter()
                if (adapter == null) {
                    synchronized(diagLock) {
                        _diagnostics.value = _diagnostics.value.copy(
                            stage = ObdConnectionStage.FAILED,
                            lastErrorCode = ObdErrorCode.ADAPTER_UNAVAILABLE,
                            lastErrorTechnicalDetail = "BluetoothAdapter.getDefaultAdapter() retornou nulo neste aparelho.",
                            recommendedActionTitle = "Módulo Bluetooth padrão do Android indisponível",
                            recommendedSteps = listOf(
                                "Algumas centrais 2DIN usam placa Bluetooth separada sem API SPP padrão.",
                                "Verifique nas Configurações da Central se o Bluetooth interno está ativo.",
                                "Caso a central bloqueie SPP Bluetooth, utilize fonte CAN/MCU ou adaptador USB OBD."
                            )
                        )
                    }
                    appendDiagEvent("Tentativa #$attempt falhou: adaptador Bluetooth nulo")
                    _snapshots.value = TelemetrySnapshot(
                        sourceType = sourceType,
                        healthState = SensorHealthState.UNAVAILABLE,
                        timestampMs = System.currentTimeMillis(),
                        diagnosticMessage = "Bluetooth indisponível ($targetMac)"
                    )
                    consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(5)
                    waitWithWakeup(computeBackoffMs(consecutiveFailures, isBackgroundMode, minMs = 6000L))
                    continue
                }

                if (!adapter.isEnabled) {
                    // Em Android 6..12, força ativação automática do Bluetooth ao iniciar a central
                    val autoEnabling = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !enableAttempted.getAndSet(true)) {
                        appendDiagEvent("Bluetooth desligado: tentando ligar automaticamente…")
                        @Suppress("DEPRECATION")
                        runCatching { adapter.enable() }.getOrDefault(false)
                    } else {
                        false
                    }

                    if (autoEnabling) {
                        delay(1800L)
                    }

                    if (!adapter.isEnabled) {
                        synchronized(diagLock) {
                            _diagnostics.value = _diagnostics.value.copy(
                                stage = ObdConnectionStage.FAILED,
                                lastErrorCode = ObdErrorCode.BLUETOOTH_DISABLED,
                                lastErrorTechnicalDetail = "BluetoothAdapter.isEnabled == false.",
                                recommendedActionTitle = "Ligue o Bluetooth da central multimídia",
                                recommendedSteps = listOf(
                                    "Toque em 'Ligar / Abrir Bluetooth' abaixo.",
                                    "Ative a chave do Bluetooth e aguarde 3 segundos.",
                                    "A launcher conectará automaticamente ao adaptador $targetMac."
                                )
                            )
                        }
                        appendDiagEvent("Tentativa #$attempt falhou: Bluetooth desligado")
                        _snapshots.value = TelemetrySnapshot(
                            sourceType = sourceType,
                            healthState = SensorHealthState.UNAVAILABLE,
                            timestampMs = System.currentTimeMillis(),
                            diagnosticMessage = "Bluetooth desativado ($targetMac)"
                        )
                        consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(5)
                        waitWithWakeup(computeBackoffMs(consecutiveFailures, isBackgroundMode, minMs = 4000L))
                        continue
                    }
                }

                val connectedOnce = connectAndPoll(adapter, attempt, fullFallback = forced || consecutiveFailures < 2)
                if (connectedOnce) {
                    consecutiveFailures = 0
                } else {
                    consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(5)
                }
                if (isActive) {
                    waitWithWakeup(computeBackoffMs(consecutiveFailures, isBackgroundMode, minMs = 2500L))
                }
            }
        }
    }

    private fun computeBackoffMs(failures: Int, background: Boolean, minMs: Long): Long {
        val base = when {
            failures <= 1 -> minMs
            failures == 2 -> minMs * 2L
            failures == 3 -> (minMs * 4L).coerceAtMost(15_000L)
            failures == 4 -> 20_000L
            else -> 30_000L
        }
        return if (background) maxOf(base, 15_000L) else base
    }

    private suspend fun waitWithWakeup(totalMs: Long) {
        val steps = (totalMs / 250L).coerceAtLeast(1L)
        for (i in 0 until steps) {
            if (forceRetrySignal.compareAndSet(true, false)) return
            delay(250L)
        }
    }

    override fun stop() {
        connectionJob?.cancel()
        connectionJob = null
        unregisterBluetoothReceiver()
        closeSocket()
    }

    private fun registerBluetoothReceiver() {
        if (btReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(bluetoothStateReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(bluetoothStateReceiver, filter)
            }
            btReceiverRegistered = true
        }
    }

    private fun unregisterBluetoothReceiver() {
        if (!btReceiverRegistered) return
        runCatching { context.unregisterReceiver(bluetoothStateReceiver) }
        btReceiverRegistered = false
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectAndPoll(adapter: BluetoothAdapter, attempt: Int, fullFallback: Boolean): Boolean {
        synchronized(diagLock) {
            _diagnostics.value = _diagnostics.value.copy(
                stage = ObdConnectionStage.CHECKING_BOND,
                lastErrorTechnicalDetail = null
            )
        }
        _snapshots.value = TelemetrySnapshot(
            sourceType = sourceType,
            healthState = SensorHealthState.CONNECTING,
            timestampMs = System.currentTimeMillis(),
            diagnosticMessage = "Conectando ao MAC $targetMac"
        )
        logger.info("OBD2", "Iniciando conexão direta sem busca para MAC $targetMac")

        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(targetMac.uppercase())
        } catch (t: Throwable) {
            logger.error("OBD2", "MAC Bluetooth inválido: $targetMac", t)
            synchronized(diagLock) {
                _diagnostics.value = _diagnostics.value.copy(
                    stage = ObdConnectionStage.FAILED,
                    lastErrorCode = ObdErrorCode.INVALID_MAC,
                    lastErrorTechnicalDetail = "${t.javaClass.simpleName}: ${t.message}",
                    recommendedActionTitle = "Endereço MAC inválido",
                    recommendedSteps = listOf(
                        "Corrija o MAC para o formato XX:XX:XX:XX:XX:XX (ex.: 00:1D:A5:68:98:8C).",
                        "Ou selecione um dos dispositivos pareados na lista ao lado."
                    )
                )
            }
            appendDiagEvent("Tentativa #$attempt: MAC inválido ($targetMac)")
            _snapshots.value = TelemetrySnapshot(
                sourceType = sourceType,
                healthState = SensorHealthState.ERROR,
                timestampMs = System.currentTimeMillis(),
                diagnosticMessage = "Endereço MAC inválido: $targetMac"
            )
            return false
        }

        var isBonded = _diagnostics.value.isDeviceBonded || (runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false))
        if (!isBonded && bondAttempted.compareAndSet(false, true)) {
            val requestedBond = runCatching {
                if (device.bondState == BluetoothDevice.BOND_NONE) {
                    device.createBond()
                } else {
                    false
                }
            }.getOrDefault(false)
            if (requestedBond) {
                appendDiagEvent("Solicitando pareamento automático com $targetMac…")
                delay(1500L)
                isBonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
            }
        }

        synchronized(diagLock) {
            _diagnostics.value = _diagnostics.value.copy(
                stage = ObdConnectionStage.CONNECTING_SOCKET,
                isDeviceBonded = isBonded
            )
        }
        appendDiagEvent("Tentativa #$attempt: abrindo RFCOMM SPP em $targetMac (pareado=$isBonded)")

        val socketResult = openSppSocketWithDiagnostics(adapter, device, fullFallback = fullFallback)
        val socket = socketResult.first
        if (socket == null) {
            val detail = socketResult.second ?: "IOException desconhecido ao conectar RFCOMM"
            val errorCode = if (!isBonded) {
                ObdErrorCode.NOT_PAIRED
            } else {
                ObdErrorCode.SOCKET_REFUSED_OR_TIMEOUT
            }
            val title = if (!isBonded) {
                "Adaptador $targetMac não está pareado no Android"
            } else {
                "Adaptador pareado, mas porta OBD-II recusou ou expirou"
            }
            val steps = if (!isBonded) {
                listOf(
                    "1. Ligue a chave do carro (ignição ON) e veja se o LED do adaptador OBD-II está aceso.",
                    "2. Toque em 'Abrir Bluetooth do Android' abaixo e pareie o dispositivo $targetMac (ou OBDII) com PIN 1234 ou 0000.",
                    "3. Se a central usar app Bluetooth próprio que esconde o pareamento, procure 'OBD' nas configurações de fábrica da central.",
                    "4. Volte para esta tela e toque em 'Testar Conexão Agora'."
                )
            } else {
                listOf(
                    "1. Confirme se a ignição do veículo está ligada (ACC/ON) — muitos adaptadores dormem com o carro desligado.",
                    "2. Feche outros apps OBD (Torque, Car Scanner) que possam estar ocupando a porta Bluetooth.",
                    "3. Retire o adaptador da porta OBD-II do carro por 5 segundos, encaixe novamente e teste outra vez.",
                    "4. Verifique se o MAC do seu adaptador na lista ao lado é realmente $targetMac."
                )
            }
            _diagnostics.value = _diagnostics.value.copy(
                stage = ObdConnectionStage.FAILED,
                lastErrorCode = errorCode,
                lastErrorTechnicalDetail = detail,
                recommendedActionTitle = title,
                recommendedSteps = steps
            )
            appendDiagEvent("Tentativa #$attempt falhou: $detail")
            _snapshots.value = TelemetrySnapshot(
                sourceType = sourceType,
                healthState = SensorHealthState.UNAVAILABLE,
                timestampMs = System.currentTimeMillis(),
                diagnosticMessage = "OBD-II $targetMac inacessível"
            )
            return false
        }

        activeSocket = socket
        try {
            val input = socket.inputStream
            val output = socket.outputStream
            _diagnostics.value = _diagnostics.value.copy(stage = ObdConnectionStage.INITIALIZING_ELM327)
            appendDiagEvent("Socket aberto! Enviando ATZ / ATE0 / ATSP0...")

            val elmVersion = initializeElm327(input, output)
            if (elmVersion == null) {
                _diagnostics.value = _diagnostics.value.copy(
                    stage = ObdConnectionStage.FAILED,
                    lastErrorCode = ObdErrorCode.ELM327_NO_RESPONSE,
                    lastErrorTechnicalDetail = "Socket RFCOMM conectou, mas o chip não respondeu aos comandos ATZ/ATE0.",
                    recommendedActionTitle = "Adaptador conectado via Bluetooth, mas ELM327 não responde",
                    recommendedSteps = listOf(
                        "1. Desconecte o adaptador da porta OBD-II do carro por 10 segundos para reiniciá-lo.",
                        "2. Confira se o dispositivo pareado em $targetMac é mesmo o scanner OBD-II (e não um fone ou celular).",
                        "3. Toque em 'Testar Conexão Agora' após religar o adaptador."
                    )
                )
                appendDiagEvent("Tentativa #$attempt: ELM327 sem resposta ao ATZ")
                return false
            }

            _diagnostics.value = _diagnostics.value.copy(
                stage = ObdConnectionStage.DISCOVERING_PIDS,
                elmVersion = elmVersion
            )
            val protocolRaw = queryCommand(input, output, "ATDP")?.replace("\r", " ")?.replace("\n", " ")?.replace(">", "")?.trim()
            val supportedPids = discoverSupportedPids(input, output)
            if (supportedPids.isEmpty()) {
                appendDiagEvent("ELM327 ($elmVersion) ok, mas 0100 retornou vazio — tentando leitura direta")
            } else {
                appendDiagEvent("Conectado ($elmVersion)! ${supportedPids.size} PIDs disponíveis")
            }

            _diagnostics.value = _diagnostics.value.copy(
                stage = ObdConnectionStage.CONNECTED,
                lastErrorCode = ObdErrorCode.NONE,
                lastErrorTechnicalDetail = null,
                recommendedActionTitle = "Conexão OBD-II operacional",
                recommendedSteps = listOf("Adaptador respondendo normalmente. Dados em tempo real ativos."),
                elmVersion = elmVersion,
                detectedProtocol = protocolRaw,
                supportedPidsCount = supportedPids.size
            )
            logger.info("OBD2", "OBD-II $targetMac conectado. PIDs detectados: ${supportedPids.size}")

            val unsupportedInSession = mutableSetOf<Int>()
            var useSingleFrameHint = true
            fun shouldQuery(pid: Int): Boolean {
                if (pid in unsupportedInSession) return false
                return supportedPids.isEmpty() || pid in supportedPids
            }

            fun pollPid(pid: Int, timeoutMs: Long = 260L): String? {
                if (!shouldQuery(pid)) return null
                val baseCmd = "01${pid.toString(16).padStart(2, '0').uppercase()}"
                val cmd = if (useSingleFrameHint) "${baseCmd}1" else baseCmd
                var resp = queryCommand(input, output, cmd, timeoutMs)
                if (useSingleFrameHint && resp != null && resp.contains('?')) {
                    useSingleFrameHint = false
                    resp = queryCommand(input, output, baseCmd, timeoutMs)
                }
                if (Elm327Parser.isUnsupportedResponse(resp) && supportedPids.isEmpty()) {
                    unsupportedInSession += pid
                    return null
                }
                return resp
            }

            var cycle = 0
            var cachedSnapshot = TelemetrySnapshot(
                sourceType = sourceType,
                healthState = SensorHealthState.CONNECTED,
                supportedPidCount = supportedPids.size,
                diagnosticMessage = "OBD-II conectado ($targetMac)"
            )

            fun emitSnapshot(
                speed: Float? = cachedSnapshot.speedKmh,
                rpm: Float? = cachedSnapshot.engineRpm,
                load: Float? = cachedSnapshot.engineLoadPercent,
                throttle: Float? = cachedSnapshot.throttlePositionPercent,
                timingAdv: Float? = cachedSnapshot.timingAdvanceDegrees,
                kml: Float? = cachedSnapshot.fuelConsumptionKmPerL,
                fuelRate: Float? = cachedSnapshot.fuelRateLitersPerHour,
                fuelLevel: Float? = cachedSnapshot.fuelLevelPercent,
                stft: Float? = cachedSnapshot.shortTermFuelTrimPercent,
                ltft: Float? = cachedSnapshot.longTermFuelTrimPercent,
                coolant: Int? = cachedSnapshot.coolantTempCelsius,
                oilTemp: Int? = cachedSnapshot.engineOilTempCelsius,
                iat: Int? = cachedSnapshot.intakeAirTempCelsius,
                ambientTemp: Int? = cachedSnapshot.ambientAirTempCelsius,
                runTime: Int? = cachedSnapshot.engineRunTimeSeconds,
                batteryVoltage: Float? = cachedSnapshot.batteryVoltage,
                ecuVoltage: Float? = cachedSnapshot.controlModuleVoltage,
                mapKpa: Int? = cachedSnapshot.intakeManifoldPressureKpa,
                maf: Float? = cachedSnapshot.mafAirFlowGramsPerSec,
                baro: Int? = cachedSnapshot.barometricPressureKpa,
                milOn: Boolean? = cachedSnapshot.milOn,
                dtcCount: Int? = cachedSnapshot.dtcCount,
                distMil: Int? = cachedSnapshot.distanceWithMilKm
            ) {
                cachedSnapshot = cachedSnapshot.copy(
                    speedKmh = speed,
                    speedOrigin = if (speed != null) SpeedDataOrigin.OBD2 else SpeedDataOrigin.NONE,
                    engineRpm = rpm,
                    engineLoadPercent = load,
                    throttlePositionPercent = throttle,
                    timingAdvanceDegrees = timingAdv,
                    fuelConsumptionKmPerL = kml,
                    fuelRateLitersPerHour = fuelRate,
                    fuelLevelPercent = fuelLevel,
                    shortTermFuelTrimPercent = stft,
                    longTermFuelTrimPercent = ltft,
                    coolantTempCelsius = coolant,
                    engineOilTempCelsius = oilTemp,
                    intakeAirTempCelsius = iat,
                    ambientAirTempCelsius = ambientTemp,
                    engineRunTimeSeconds = runTime,
                    batteryVoltage = batteryVoltage,
                    controlModuleVoltage = ecuVoltage,
                    intakeManifoldPressureKpa = mapKpa,
                    mafAirFlowGramsPerSec = maf,
                    barometricPressureKpa = baro,
                    milOn = milOn,
                    dtcCount = dtcCount,
                    distanceWithMilKm = distMil,
                    supportedPidCount = supportedPids.size,
                    sourceType = sourceType,
                    healthState = SensorHealthState.CONNECTED,
                    timestampMs = System.currentTimeMillis(),
                    diagnosticMessage = "OBD-II conectado ($targetMac)"
                )
                _snapshots.value = cachedSnapshot
            }

            // Fila de sensores lentos rotacionados 1 por vez para nunca travar Velocidade e RPM
            var slowCursor = 0
            val slowPollSteps: List<() -> Unit> = listOf(
                { pollPid(0x05)?.let { Elm327Parser.parseCoolantTempC(it) }?.let { emitSnapshot(coolant = it) } },
                { pollPid(0x2F)?.let { Elm327Parser.parseFuelLevelPercent(it) }?.let { emitSnapshot(fuelLevel = it) } },
                { pollPid(0x06)?.let { Elm327Parser.parseShortTermFuelTrim(it) }?.let { emitSnapshot(stft = it) } },
                { pollPid(0x07)?.let { Elm327Parser.parseLongTermFuelTrim(it) }?.let { emitSnapshot(ltft = it) } },
                { queryCommand(input, output, "ATRV", 260L)?.let { Elm327Parser.parseAtVoltage(it) }?.let { emitSnapshot(batteryVoltage = it) } },
                { pollPid(0x42)?.let { Elm327Parser.parseControlModuleVoltage(it) }?.let { emitSnapshot(ecuVoltage = it) } },
                { pollPid(0x0F)?.let { Elm327Parser.parseIntakeAirTempC(it) }?.let { emitSnapshot(iat = it) } },
                { pollPid(0x5C)?.let { Elm327Parser.parseEngineOilTempC(it) }?.let { emitSnapshot(oilTemp = it) } },
                { pollPid(0x46)?.let { Elm327Parser.parseAmbientAirTempC(it) }?.let { emitSnapshot(ambientTemp = it) } },
                { pollPid(0x0E)?.let { Elm327Parser.parseTimingAdvanceDegrees(it) }?.let { emitSnapshot(timingAdv = it) } },
                { pollPid(0x33)?.let { Elm327Parser.parseBarometricPressureKpa(it) }?.let { emitSnapshot(baro = it) } },
                { pollPid(0x1F)?.let { Elm327Parser.parseEngineRunTimeSeconds(it) }?.let { emitSnapshot(runTime = it) } },
                { pollPid(0x21)?.let { Elm327Parser.parseDistanceWithMilKm(it) }?.let { emitSnapshot(distMil = it) } },
                {
                    pollPid(0x01)?.let { Elm327Parser.parseMilAndDtcCount(it) }?.let { (mil, dtc) ->
                        emitSnapshot(milOn = mil, dtcCount = dtc)
                    }
                }
            )

            while (connectionJob?.isActive == true && socket.isConnected) {
                // 1. Prioridade máxima: Velocidade (010D) com emissão imediata
                val latestSpeed = pollPid(0x0D, timeoutMs = 240L)?.let { Elm327Parser.parseSpeedKmh(it) }
                    ?: cachedSnapshot.speedKmh
                val updatedKmlOnSpeed = Elm327Parser.computeFuelConsumptionKmPerL(
                    latestSpeed,
                    cachedSnapshot.fuelRateLitersPerHour
                )
                emitSnapshot(speed = latestSpeed, kml = updatedKmlOnSpeed)

                // 2. Prioridade máxima: RPM (010C) com emissão imediata
                val latestRpm = pollPid(0x0C, timeoutMs = 240L)?.let { Elm327Parser.parseEngineRpm(it) }
                    ?: cachedSnapshot.engineRpm
                emitSnapshot(rpm = latestRpm)

                // 3. Apenas 1 sensor de combustível/condução intercalado por subciclo
                when (cycle % 4) {
                    0 -> {
                        val directFuelRate = pollPid(0x5E)?.let { Elm327Parser.parseEngineFuelRateLitersPerHour(it) }
                        val newMaf = if (directFuelRate == null) {
                            pollPid(0x10)?.let { Elm327Parser.parseMafGramsPerSec(it) } ?: cachedSnapshot.mafAirFlowGramsPerSec
                        } else {
                            cachedSnapshot.mafAirFlowGramsPerSec
                        }
                        val effectiveFuelRate = directFuelRate ?: Elm327Parser.computeFuelRateLitersPerHour(newMaf)
                        val kml = Elm327Parser.computeFuelConsumptionKmPerL(cachedSnapshot.speedKmh, effectiveFuelRate)
                        emitSnapshot(maf = newMaf, fuelRate = effectiveFuelRate, kml = kml)
                    }
                    1 -> {
                        val newMaf = pollPid(0x10)?.let { Elm327Parser.parseMafGramsPerSec(it) } ?: cachedSnapshot.mafAirFlowGramsPerSec
                        val effectiveFuelRate = if (shouldQuery(0x5E) && cachedSnapshot.fuelRateLitersPerHour != null) {
                            cachedSnapshot.fuelRateLitersPerHour
                        } else {
                            Elm327Parser.computeFuelRateLitersPerHour(newMaf)
                        }
                        val kml = Elm327Parser.computeFuelConsumptionKmPerL(cachedSnapshot.speedKmh, effectiveFuelRate)
                        emitSnapshot(maf = newMaf, fuelRate = effectiveFuelRate, kml = kml)
                    }
                    2 -> {
                        val tps = pollPid(0x11)?.let { Elm327Parser.parseThrottlePercent(it) } ?: cachedSnapshot.throttlePositionPercent
                        emitSnapshot(throttle = tps)
                    }
                    3 -> {
                        val load = pollPid(0x04)?.let { Elm327Parser.parseEngineLoadPercent(it) } ?: cachedSnapshot.engineLoadPercent
                        val map = pollPid(0x0B)?.let { Elm327Parser.parseMapKpa(it) } ?: cachedSnapshot.intakeManifoldPressureKpa
                        emitSnapshot(load = load, mapKpa = map)
                    }
                }

                // 4. Sensores lentos: carga inicial essencial no ciclo 0, depois 1 por vez a cada 6 ciclos
                if (cycle == 0) {
                    pollPid(0x05)?.let { Elm327Parser.parseCoolantTempC(it) }?.let { emitSnapshot(coolant = it) }
                    pollPid(0x2F)?.let { Elm327Parser.parseFuelLevelPercent(it) }?.let { emitSnapshot(fuelLevel = it) }
                    queryCommand(input, output, "ATRV", 260L)?.let { Elm327Parser.parseAtVoltage(it) }?.let { emitSnapshot(batteryVoltage = it) }
                    pollPid(0x01)?.let { Elm327Parser.parseMilAndDtcCount(it) }?.let { (mil, dtc) ->
                        emitSnapshot(milOn = mil, dtcCount = dtc)
                    }
                } else if (cycle % 6 == 0) {
                    slowPollSteps[slowCursor % slowPollSteps.size].invoke()
                    slowCursor++
                }

                cycle++
                // Pausa cooperativa leve evita giro excessivo de CPU mantendo baixa latência
                delay(25L)
            }
            return true
        } catch (io: IOException) {
            logger.warn("OBD2", "Conexão OBD-II encerrada ($targetMac): ${io.message}")
            synchronized(diagLock) {
                _diagnostics.value = _diagnostics.value.copy(
                    stage = ObdConnectionStage.FAILED,
                    lastErrorCode = ObdErrorCode.IO_DISCONNECTED,
                    lastErrorTechnicalDetail = "IOException: ${io.message}",
                    recommendedActionTitle = "Conexão Bluetooth perdida durante leitura",
                    recommendedSteps = listOf(
                        "1. Verifique se a ignição permanece ligada.",
                        "2. Confira se o adaptador OBD-II está bem encaixado na tomada do carro.",
                        "3. A launcher tentará reconectar automaticamente em segundos."
                    )
                )
            }
            appendDiagEvent("Conexão perdida: ${io.message}")
            _snapshots.value = TelemetrySnapshot(
                sourceType = sourceType,
                healthState = SensorHealthState.RECOVERING,
                timestampMs = System.currentTimeMillis(),
                diagnosticMessage = "Reconectando OBD-II ($targetMac)"
            )
            return false
        } finally {
            closeSocket()
        }
    }

    private fun discoverSupportedPids(input: InputStream, output: OutputStream): Set<Int> {
        val supported = mutableSetOf<Int>()
        val raw00 = queryCommand(input, output, "0100", timeoutMs = 1100L) ?: return supported
        supported += Elm327Parser.parseSupportedPids(raw00, 0x00)
        if (0x20 in supported) {
            queryCommand(input, output, "0120", timeoutMs = 900L)?.let {
                supported += Elm327Parser.parseSupportedPids(it, 0x20)
            }
        }
        if (0x40 in supported) {
            queryCommand(input, output, "0140", timeoutMs = 900L)?.let {
                supported += Elm327Parser.parseSupportedPids(it, 0x40)
            }
        }
        return supported
    }

    @SuppressLint("MissingPermission")
    private fun openSppSocketWithDiagnostics(
        adapter: BluetoothAdapter,
        device: BluetoothDevice,
        fullFallback: Boolean
    ): Pair<BluetoothSocket?, String?> {
        runCatching { adapter.cancelDiscovery() }
        val errors = mutableListOf<String>()

        fun tryConnectWithTimeout(label: String, createSocket: () -> BluetoothSocket): BluetoothSocket? {
            if (!connectTaskInFlight.compareAndSet(false, true)) {
                errors += "$label: tentativa anterior ainda liberando socket Bluetooth"
                return null
            }
            val sock = try {
                createSocket()
            } catch (t: Throwable) {
                connectTaskInFlight.set(false)
                errors += "$label: ${t.message ?: t.javaClass.simpleName}"
                return null
            }

            val future = connectExecutor.submit<Unit> {
                try {
                    sock.connect()
                } finally {
                    connectTaskInFlight.set(false)
                }
            }
            return try {
                future.get(3800L, TimeUnit.MILLISECONDS)
                sock
            } catch (t: Throwable) {
                future.cancel(true)
                runCatching { sock.close() }
                val causeMsg = t.cause?.message ?: t.message ?: t.javaClass.simpleName
                errors += "$label: $causeMsg"
                null
            }
        }

        // Camada 1: SPP Inseguro (evita travamento de PIN em centrais Android 6-10)
        tryConnectWithTimeout("SPP inseguro") {
            device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
        }?.let { return it to null }

        // Camada 2: SPP Seguro padrão
        tryConnectWithTimeout("SPP seguro") {
            device.createRfcommSocketToServiceRecord(SPP_UUID)
        }?.let { return it to null }

        if (!fullFallback) {
            return null to errors.joinToString(" | ")
        }

        // Camada 3: Fallback RFCOMM inseguro canal 1 (Android 6-10 sem SDP válido)
        tryConnectWithTimeout("RFCOMM inseguro ch1") {
            val method = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
            method.invoke(device, 1) as BluetoothSocket
        }?.let { return it to null }

        // Camada 4: Fallback RFCOMM seguro canal 1
        tryConnectWithTimeout("RFCOMM seguro ch1") {
            val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            method.invoke(device, 1) as BluetoothSocket
        }?.let { return it to null }

        // Camada 5: Fallback RFCOMM inseguro canal 2 (quando canal 1 está ocupado por HFP da central)
        tryConnectWithTimeout("RFCOMM inseguro ch2") {
            val method = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
            method.invoke(device, 2) as BluetoothSocket
        }?.let { return it to null }

        // Camada 6: Fallback RFCOMM seguro canal 2
        tryConnectWithTimeout("RFCOMM seguro ch2") {
            val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            method.invoke(device, 2) as BluetoothSocket
        }?.let { return it to null }

        return null to errors.joinToString(" | ")
    }

    private fun initializeElm327(input: InputStream, output: OutputStream): String? {
        var versionResponse: String? = null
        val atzRaw = queryCommand(input, output, "ATZ", timeoutMs = 1100L)
        val ate0Raw = queryCommand(input, output, "ATE0", timeoutMs = 900L)
        if (atzRaw != null) {
            versionResponse = atzRaw.replace("\r", " ").replace("\n", " ").replace(">", "").trim()
                .ifBlank { "ELM327" }
        } else if (ate0Raw != null) {
            versionResponse = "ELM327"
        }
        if (versionResponse == null) return null

        // ATL0/ATS0/ATH0 reduzem bytes; ATAT2 e ATST0A reduzem drasticamente o atraso por comando
        val extraInit = listOf("ATL0", "ATS0", "ATH0", "ATAT2", "ATST0A", "ATSP0")
        for (cmd in extraInit) {
            sendCommand(output, cmd)
            readUntilPrompt(input, timeoutMs = if (cmd == "ATSP0") 1000L else 500L)
        }
        return versionResponse
    }

    private fun queryCommand(
        input: InputStream,
        output: OutputStream,
        cmd: String,
        timeoutMs: Long = 300L
    ): String? {
        drainPendingBytes(input)
        sendCommand(output, cmd)
        return readUntilPrompt(input, timeoutMs = timeoutMs)
    }

    private fun drainPendingBytes(input: InputStream) {
        val avail = input.available()
        if (avail > 0) {
            val discard = ByteArray(avail.coerceAtMost(512))
            input.read(discard)
        }
    }

    private fun sendCommand(output: OutputStream, cmd: String) {
        output.write("$cmd\r".toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun readUntilPrompt(input: InputStream, timeoutMs: Long): String? {
        val sb = StringBuilder(64)
        val deadline = System.currentTimeMillis() + timeoutMs
        val buffer = ByteArray(128)
        while (System.currentTimeMillis() < deadline) {
            val avail = input.available()
            if (avail > 0) {
                val read = input.read(buffer, 0, avail.coerceAtMost(buffer.size))
                if (read > 0) {
                    val chunk = String(buffer, 0, read, Charsets.US_ASCII)
                    sb.append(chunk)
                    if (chunk.indexOf('>') >= 0) {
                        return sb.toString()
                    }
                }
            } else {
                Thread.sleep(6L)
            }
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    private fun resolveBluetoothAdapter(): BluetoothAdapter? = runCatching {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        @Suppress("DEPRECATION")
        bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
    }.getOrNull()

    private fun closeSocket() {
        runCatching { activeSocket?.close() }
        activeSocket = null
    }

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}

/**
 * Adaptador de produção para Barramento CAN (serial/HAL OEM).
 */
class CanBusTelemetryAdapter(
    private val logger: DiagnosticLogger
) : TelemetryDataSource {
    override val sourceType = TelemetrySourceType.REAL_CAN_BUS
    private val _snapshots = MutableStateFlow(unavailableSnapshot(sourceType, "Barramento CAN não detectado"))
    override val snapshots: Flow<TelemetrySnapshot> = _snapshots.asStateFlow()

    override fun start() {
        logger.info("TelemetryCAN", "Aguardando interface de barramento CAN do veículo.")
        _snapshots.value = unavailableSnapshot(sourceType, "Interface CAN desconectada")
    }

    override fun stop() = Unit
}

/**
 * Adaptador de produção para API nativa/MCU do fabricante da central 2DIN.
 */
class VendorMcuTelemetryAdapter(
    private val logger: DiagnosticLogger
) : TelemetryDataSource {
    override val sourceType = TelemetrySourceType.REAL_VENDOR_MCU
    private val _snapshots = MutableStateFlow(unavailableSnapshot(sourceType, "SDK MCU do fabricante ausente"))
    override val snapshots: Flow<TelemetrySnapshot> = _snapshots.asStateFlow()

    override fun start() {
        logger.info("TelemetryMCU", "Verificando ponte MCU OEM da central multimídia.")
        _snapshots.value = unavailableSnapshot(sourceType, "Ponte MCU não disponível neste hardware")
    }

    override fun stop() = Unit
}

/**
 * Adaptador de produção para Broadcast Android específico do equipamento.
 */
class BroadcastTelemetryAdapter(
    private val context: Context,
    private val logger: DiagnosticLogger
) : TelemetryDataSource {
    override val sourceType = TelemetrySourceType.REAL_BROADCAST
    private val _snapshots = MutableStateFlow(unavailableSnapshot(sourceType, "Aguardando broadcast veicular"))
    override val snapshots: Flow<TelemetrySnapshot> = _snapshots.asStateFlow()

    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            val speed = if (intent.hasExtra(EXTRA_SPEED_KMH)) intent.getFloatExtra(EXTRA_SPEED_KMH, 0f) else null
            val rpm = if (intent.hasExtra(EXTRA_ENGINE_RPM)) intent.getFloatExtra(EXTRA_ENGINE_RPM, 0f) else null
            val temp = if (intent.hasExtra(EXTRA_COOLANT_TEMP)) intent.getIntExtra(EXTRA_COOLANT_TEMP, 0) else null
            val consumption = if (intent.hasExtra(EXTRA_CONSUMPTION_KML)) intent.getFloatExtra(EXTRA_CONSUMPTION_KML, 0f) else null

            _snapshots.value = TelemetrySnapshot(
                speedKmh = speed,
                speedOrigin = if (speed != null) SpeedDataOrigin.OTHER_SENSOR else SpeedDataOrigin.NONE,
                engineRpm = rpm,
                coolantTempCelsius = temp,
                fuelConsumptionKmPerL = consumption,
                sourceType = sourceType,
                healthState = if (speed != null || rpm != null || temp != null || consumption != null) {
                    SensorHealthState.CONNECTED
                } else {
                    SensorHealthState.UNAVAILABLE
                },
                timestampMs = System.currentTimeMillis(),
                diagnosticMessage = "Broadcast recebido"
            )
        }
    }

    override fun start() {
        if (!registered) {
            val filter = IntentFilter(ACTION_VEHICLE_TELEMETRY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
            registered = true
            logger.info("TelemetryBroadcast", "Escutando $ACTION_VEHICLE_TELEMETRY")
        }
    }

    override fun stop() {
        if (registered) {
            runCatching { context.unregisterReceiver(receiver) }
            registered = false
        }
    }

    companion object {
        const val ACTION_VEHICLE_TELEMETRY = "com.cruze.launcher.VEHICLE_TELEMETRY"
        const val EXTRA_SPEED_KMH = "speed_kmh"
        const val EXTRA_ENGINE_RPM = "engine_rpm"
        const val EXTRA_COOLANT_TEMP = "coolant_temp_c"
        const val EXTRA_CONSUMPTION_KML = "fuel_consumption_kml"
    }
}

private fun unavailableSnapshot(sourceType: TelemetrySourceType, message: String) = TelemetrySnapshot(
    speedKmh = null,
    speedOrigin = SpeedDataOrigin.NONE,
    engineRpm = null,
    coolantTempCelsius = null,
    fuelConsumptionKmPerL = null,
    sourceType = sourceType,
    healthState = SensorHealthState.UNAVAILABLE,
    timestampMs = System.currentTimeMillis(),
    diagnosticMessage = message
)

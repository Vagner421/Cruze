package com.example.models

enum class SpeedUnit(val suffix: String) {
    KMH("km/h"),
    MPH("mph")
}

enum class ConsumptionUnit(val suffix: String) {
    KM_PER_L("km/l"),
    L_PER_100KM("L/100km")
}

enum class TelemetrySourceType(val displayName: String) {
    REAL_OBD2("OBD-II Bluetooth"),
    REAL_CAN_BUS("Barramento CAN"),
    REAL_VENDOR_MCU("API da Central / MCU"),
    REAL_BROADCAST("Broadcast do Veículo")
}

enum class SpeedDataOrigin {
    NONE,
    GPS,
    OBD2,
    OTHER_SENSOR
}

enum class SensorHealthState(val label: String) {
    CONNECTED("Conectado"),
    CONNECTING("Conectando"),
    GPS_FALLBACK("Velocidade via GPS"),
    UNAVAILABLE("Sem dados"),
    ERROR("Falha de leitura"),
    RECOVERING("Reconectando")
}

enum class TelemetryCategory(val label: String) {
    ALL("Tudo"),
    DRIVING("Condução"),
    FUEL("Combustível"),
    ENGINE("Motor"),
    AIR_ELECTRICAL("Ar & Elétrica"),
    DIAGNOSTICS("Diagnóstico")
}

data class TelemetrySnapshot(
    // Condução
    val speedKmh: Float? = null,
    val speedOrigin: SpeedDataOrigin = SpeedDataOrigin.NONE,
    val engineRpm: Float? = null,
    val engineLoadPercent: Float? = null,
    val throttlePositionPercent: Float? = null,
    val timingAdvanceDegrees: Float? = null,

    // Combustível
    val fuelConsumptionKmPerL: Float? = null,
    val fuelRateLitersPerHour: Float? = null,
    val fuelLevelPercent: Float? = null,
    val shortTermFuelTrimPercent: Float? = null,
    val longTermFuelTrimPercent: Float? = null,

    // Motor & Térmico
    val coolantTempCelsius: Int? = null,
    val engineOilTempCelsius: Int? = null,
    val intakeAirTempCelsius: Int? = null,
    val ambientAirTempCelsius: Int? = null,
    val engineRunTimeSeconds: Int? = null,

    // Ar, Pressão & Elétrica
    val batteryVoltage: Float? = null,
    val controlModuleVoltage: Float? = null,
    val intakeManifoldPressureKpa: Int? = null,
    val mafAirFlowGramsPerSec: Float? = null,
    val barometricPressureKpa: Int? = null,

    // Diagnóstico ECU
    val milOn: Boolean? = null,
    val dtcCount: Int? = null,
    val distanceWithMilKm: Int? = null,
    val supportedPidCount: Int = 0,

    // Metadados
    val sourceType: TelemetrySourceType = TelemetrySourceType.REAL_OBD2,
    val healthState: SensorHealthState = SensorHealthState.UNAVAILABLE,
    val timestampMs: Long = 0L,
    val diagnosticMessage: String? = null
)

enum class ObdConnectionStage(val label: String) {
    IDLE("Aguardando início"),
    CHECKING_PERMISSION("Verificando permissão Bluetooth"),
    CHECKING_ADAPTER("Verificando adaptador Bluetooth"),
    CHECKING_BOND("Verificando pareamento"),
    CONNECTING_SOCKET("Abrindo canal RFCOMM SPP"),
    INITIALIZING_ELM327("Inicializando chip ELM327"),
    DISCOVERING_PIDS("Consultando sensores da ECU"),
    CONNECTED("Conectado e recebendo dados"),
    FAILED("Falha na conexão")
}

enum class ObdErrorCode(val label: String) {
    NONE("Sem falhas"),
    PERMISSION_MISSING("Permissão Bluetooth ausente"),
    ADAPTER_UNAVAILABLE("Hardware Bluetooth indisponível"),
    BLUETOOTH_DISABLED("Bluetooth desligado"),
    INVALID_MAC("Endereço MAC inválido"),
    NOT_PAIRED("Adaptador não pareado"),
    SOCKET_REFUSED_OR_TIMEOUT("Porta RFCOMM recusada ou sem resposta"),
    ELM327_NO_RESPONSE("ELM327 não respondeu aos comandos AT"),
    ECU_NO_DATA("ECU do veículo não respondeu (NO DATA)"),
    IO_DISCONNECTED("Conexão interrompida")
}

data class BondedBluetoothDeviceInfo(
    val name: String,
    val mac: String
)

data class ObdConnectionDiagnostics(
    val targetMac: String = LauncherSettings.DEFAULT_OBD_MAC,
    val stage: ObdConnectionStage = ObdConnectionStage.IDLE,
    val bluetoothPermissionGranted: Boolean = false,
    val bluetoothAdapterAvailable: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val isDeviceBonded: Boolean = false,
    val bondedDeviceName: String? = null,
    val bondedDevices: List<BondedBluetoothDeviceInfo> = emptyList(),
    val attemptCount: Int = 0,
    val lastAttemptTimestampMs: Long = 0L,
    val lastErrorCode: ObdErrorCode = ObdErrorCode.NONE,
    val lastErrorTechnicalDetail: String? = null,
    val recommendedActionTitle: String = "Aguardando verificação do adaptador",
    val recommendedSteps: List<String> = emptyList(),
    val elmVersion: String? = null,
    val detectedProtocol: String? = null,
    val supportedPidsCount: Int = 0,
    val recentEvents: List<String> = emptyList()
)

data class TripHistoryRecord(
    val id: Long = 0L,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationMs: Long,
    val distanceKm: Float,
    val fuelLiters: Float,
    val avgConsumptionKmPerL: Float?,
    val avgSpeedKmh: Float?,
    val maxSpeedKmh: Float,
    val wasAutoSaved: Boolean = false
)

data class FuelEconomySummary(
    val overallDistanceKm: Float = 0f,
    val overallFuelLiters: Float = 0f,
    val overallConsumptionKmPerL: Float? = null,
    val currentTripStartedAtMs: Long = 0L,
    val currentTripDurationMs: Long = 0L,
    val currentTripDistanceKm: Float = 0f,
    val currentTripFuelLiters: Float = 0f,
    val currentTripConsumptionKmPerL: Float? = null,
    val currentTripAvgSpeedKmh: Float? = null,
    val currentTripMaxSpeedKmh: Float = 0f,
    val isTripActive: Boolean = false
)


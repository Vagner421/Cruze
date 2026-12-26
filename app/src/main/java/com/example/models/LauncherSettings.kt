package com.example.models

enum class AccentIntensity(val label: String, val factor: Float) {
    SUBTLE("Discreto", 0.75f),
    BALANCED("Equilibrado", 1.0f),
    HIGH("Intenso", 1.2f)
}

enum class FontScalePreset(val label: String, val multiplier: Float) {
    COMPACT("Compacta", 0.92f),
    STANDARD("Padrão OEM", 1.0f),
    LARGE("Ampliada", 1.14f)
}

enum class ThemeMode(val label: String) {
    DARK("Escuro"),
    LIGHT("Claro (Dia)"),
    AUTO("Automático")
}

enum class WallpaperVariant(val label: String) {
    STUDIO("Estúdio"),
    SHOWROOM("Showroom");

    fun next(): WallpaperVariant = when (this) {
        STUDIO -> SHOWROOM
        SHOWROOM -> STUDIO
    }
}

data class LauncherSettings(
    // Aparência
    val themeMode: ThemeMode = ThemeMode.DARK,
    val wallpaperVariant: WallpaperVariant = WallpaperVariant.STUDIO,
    val pureBlackBackground: Boolean = false,
    val accentIntensity: AccentIntensity = AccentIntensity.BALANCED,
    val interfaceBrightness: Float = 1.0f,
    val fontScale: FontScalePreset = FontScalePreset.STANDARD,
    val showAlbumArt: Boolean = true,
    val autoNightMode: Boolean = false,

    // Música
    val resumeLastTrack: Boolean = true,
    val autoPlayOnStart: Boolean = false,
    val defaultRepeatMode: RepeatMode = RepeatMode.ALL,
    val initialVolume: Float = 0.70f,
    val volumeNormalization: Boolean = true,
    val crossfadeSeconds: Int = DEFAULT_CROSSFADE_SECONDS,
    val eqSettings: AudioEqSettings = AudioEqSettings(),
    val usbTreeUri: String? = null,

    // Telemetria (OBD-II Bluetooth MAC 00:1D:A5:68:98:8C como padrão imediato)
    val speedUnit: SpeedUnit = SpeedUnit.KMH,
    val consumptionUnit: ConsumptionUnit = ConsumptionUnit.KM_PER_L,
    val showRpmGauge: Boolean = true,
    val showEngineTemp: Boolean = true,
    val telemetrySource: TelemetrySourceType = TelemetrySourceType.REAL_OBD2,
    val useGpsSpeedFallback: Boolean = true,
    val obdBluetoothMac: String = DEFAULT_OBD_MAC,
    val rpmCalibrationFactor: Float = 1.0f,
    val speedCalibrationFactor: Float = 1.0f,

    // Alertas inteligentes (Cruze 1.8 Ecotec — DTC pendente desativado na Home)
    val alertsEnabled: Boolean = true,
    val fuelAlertWarningPercent: Int = DEFAULT_FUEL_ALERT_WARNING_PERCENT,
    val fuelAlertCriticalPercent: Int = DEFAULT_FUEL_ALERT_CRITICAL_PERCENT,
    val alertMilEnabled: Boolean = true,
    val alertBatteryCriticalRunningEnabled: Boolean = true,
    val alertBatteryOffEnabled: Boolean = false,
    val alertBatteryHighEnabled: Boolean = false,
    val alertCoolantEnabled: Boolean = true,
    val alertColdThermostatEnabled: Boolean = true,
    val alertOilEnabled: Boolean = true,
    val alertFuelTrimEnabled: Boolean = true,
    val alertIntakeHotEnabled: Boolean = true,
    val alertRpmHighEnabled: Boolean = true,

    // Mapa GPS
    val mapOfflineOnlyMode: Boolean = false,
    val mapUsbTreeUri: String? = null,

    // Atalhos (4 espaços configuráveis na barra inferior)
    val shortcut1: ShortcutConfig = ShortcutConfig(
        slot = ShortcutSlot.SHORTCUT_1,
        kind = ShortcutKind.TELEMETRY,
        customLabel = "TELEMETRIA"
    ),
    val shortcut2: ShortcutConfig = ShortcutConfig(
        slot = ShortcutSlot.SHORTCUT_2,
        kind = ShortcutKind.PLAYER,
        customLabel = "PLAYER"
    ),
    val shortcut3: ShortcutConfig = ShortcutConfig(ShortcutSlot.SHORTCUT_3),
    val shortcut4: ShortcutConfig = ShortcutConfig(ShortcutSlot.SHORTCUT_4),

    // Sistema
    val fastStartup: Boolean = true,
    val autoStartOnBoot: Boolean = true,
    val keepScreenOn: Boolean = true,
    val lockLandscape: Boolean = true,
    val audioFeedbackEnabled: Boolean = false,
    val updateRepoSlug: String = DEFAULT_UPDATE_REPO_SLUG
) {
    fun shortcutFor(slot: ShortcutSlot): ShortcutConfig = when (slot) {
        ShortcutSlot.SHORTCUT_1 -> shortcut1
        ShortcutSlot.SHORTCUT_2 -> shortcut2
        ShortcutSlot.SHORTCUT_3 -> shortcut3
        ShortcutSlot.SHORTCUT_4 -> shortcut4
    }

    companion object {
        const val DEFAULT_OBD_MAC = "00:1D:A5:68:98:8C"
        const val DEFAULT_UPDATE_REPO_SLUG = "Vagner421/meu-app-atualiza-o-"
        const val DEFAULT_CROSSFADE_SECONDS = 3
        const val MIN_CROSSFADE_SECONDS = 0
        const val MAX_CROSSFADE_SECONDS = 10
        const val DEFAULT_FUEL_ALERT_WARNING_PERCENT = 10
        const val DEFAULT_FUEL_ALERT_CRITICAL_PERCENT = 5
        const val MIN_FUEL_WARNING_PERCENT = 5
        const val MAX_FUEL_WARNING_PERCENT = 30
        const val MIN_FUEL_CRITICAL_PERCENT = 2
        const val MAX_FUEL_CRITICAL_PERCENT = 15
    }
}

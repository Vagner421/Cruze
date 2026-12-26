package com.example.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.models.AccentIntensity
import com.example.models.AudioEqSettings
import com.example.models.ConsumptionUnit
import com.example.models.EqPreset
import com.example.models.FontScalePreset
import com.example.models.LauncherSettings
import com.example.models.RepeatMode
import com.example.models.ShortcutConfig
import com.example.models.ShortcutKind
import com.example.models.ShortcutSlot
import com.example.models.SpeedUnit
import com.example.models.TelemetrySourceType
import com.example.models.ThemeMode
import com.example.models.WallpaperVariant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.cruzeSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "cruze_launcher_prefs")
private val Context.cruzePlaybackDataStore: DataStore<Preferences> by preferencesDataStore(name = "cruze_playback_prefs")

data class PlaybackPersistenceState(
    val lastTrackPath: String = "",
    val lastPositionMs: Long = 0L,
    val volume: Float = 0.75f,
    val muted: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.ALL
)

interface SettingsRepository {
    val settings: Flow<LauncherSettings>
    val playbackState: Flow<PlaybackPersistenceState>
    suspend fun getSettingsOnce(): LauncherSettings
    suspend fun updateSettings(transform: (LauncherSettings) -> LauncherSettings)
    suspend fun resetDefaults()
    suspend fun savePlaybackState(
        trackPath: String,
        positionMs: Long,
        volume: Float,
        muted: Boolean,
        repeatMode: RepeatMode
    )
}

class DataStoreSettingsRepository(context: Context) : SettingsRepository {
    private val dataStore = context.cruzeSettingsDataStore
    private val playbackDataStore = context.cruzePlaybackDataStore

    override val settings: Flow<LauncherSettings> = dataStore.data
        .map { prefs -> decodeSettings(prefs) }
        .distinctUntilChanged()

    override val playbackState: Flow<PlaybackPersistenceState> = playbackDataStore.data
        .map { prefs ->
            PlaybackPersistenceState(
                lastTrackPath = prefs[KEY_LAST_TRACK_PATH] ?: "",
                lastPositionMs = prefs[KEY_LAST_POSITION_MS] ?: 0L,
                volume = prefs[KEY_VOLUME] ?: 0.75f,
                muted = prefs[KEY_MUTED] ?: false,
                repeatMode = enumOrDefault(prefs[KEY_REPEAT_MODE], RepeatMode.ALL)
            )
        }
        .distinctUntilChanged()

    override suspend fun getSettingsOnce(): LauncherSettings = decodeSettings(dataStore.data.first())

    override suspend fun updateSettings(transform: (LauncherSettings) -> LauncherSettings) {
        dataStore.edit { prefs ->
            val current = decodeSettings(prefs)
            val updated = transform(current)
            prefs[KEY_THEME_MODE] = updated.themeMode.name
            prefs[KEY_WALLPAPER_VARIANT] = updated.wallpaperVariant.name
            prefs[KEY_PURE_BLACK] = updated.pureBlackBackground
            prefs[KEY_ACCENT_INTENSITY] = updated.accentIntensity.name
            prefs[KEY_BRIGHTNESS] = updated.interfaceBrightness
            prefs[KEY_FONT_SCALE] = updated.fontScale.name
            prefs[KEY_SHOW_ALBUM_ART] = updated.showAlbumArt
            prefs[KEY_AUTO_NIGHT_MODE] = updated.autoNightMode
            prefs[KEY_RESUME_LAST_TRACK] = updated.resumeLastTrack
            prefs[KEY_AUTO_PLAY_START] = updated.autoPlayOnStart
            prefs[KEY_REPEAT_MODE] = updated.defaultRepeatMode.name
            prefs[KEY_INITIAL_VOLUME] = updated.initialVolume
            prefs[KEY_VOLUME_NORM] = updated.volumeNormalization
            prefs[KEY_CROSSFADE_SECONDS] = updated.crossfadeSeconds
                .coerceIn(LauncherSettings.MIN_CROSSFADE_SECONDS, LauncherSettings.MAX_CROSSFADE_SECONDS)
            val eq = updated.eqSettings.normalized()
            prefs[KEY_EQ_ENABLED] = eq.enabled
            prefs[KEY_EQ_PRESET] = eq.preset.name
            prefs[KEY_EQ_BAND_LEVELS] = AudioEqSettings.encodeBandLevels(eq.bandLevelsMb)
            prefs[KEY_EQ_BASS_BOOST] = eq.bassBoostStrength
            prefs[KEY_EQ_VIRTUALIZER] = eq.virtualizerStrength
            prefs[KEY_EQ_LOUDNESS_MB] = eq.loudnessGainMb
            prefs[KEY_EQ_BALANCE] = eq.audioBalance
            updated.usbTreeUri?.let { prefs[KEY_USB_TREE_URI] = it } ?: prefs.remove(KEY_USB_TREE_URI)
            prefs[KEY_SPEED_UNIT] = updated.speedUnit.name
            prefs[KEY_CONSUMPTION_UNIT] = updated.consumptionUnit.name
            prefs[KEY_SHOW_RPM] = updated.showRpmGauge
            prefs[KEY_SHOW_TEMP] = updated.showEngineTemp
            prefs[KEY_TELEMETRY_SOURCE] = updated.telemetrySource.name
            prefs[KEY_GPS_SPEED_FALLBACK] = updated.useGpsSpeedFallback
            prefs[KEY_OBD_MAC] = updated.obdBluetoothMac
            prefs[KEY_RPM_CALIBRATION] = updated.rpmCalibrationFactor
            prefs[KEY_SPEED_CALIBRATION] = updated.speedCalibrationFactor
            val safeWarn = updated.fuelAlertWarningPercent.coerceIn(
                LauncherSettings.MIN_FUEL_WARNING_PERCENT,
                LauncherSettings.MAX_FUEL_WARNING_PERCENT
            )
            val safeCrit = updated.fuelAlertCriticalPercent.coerceIn(
                LauncherSettings.MIN_FUEL_CRITICAL_PERCENT,
                (safeWarn - 1).coerceAtLeast(LauncherSettings.MIN_FUEL_CRITICAL_PERCENT)
            )
            prefs[KEY_ALERTS_ENABLED] = updated.alertsEnabled
            prefs[KEY_FUEL_ALERT_WARNING_PCT] = safeWarn
            prefs[KEY_FUEL_ALERT_CRITICAL_PCT] = safeCrit
            prefs[KEY_ALERT_MIL_ENABLED] = updated.alertMilEnabled
            prefs[KEY_ALERT_BATTERY_CRIT_RUN] = updated.alertBatteryCriticalRunningEnabled
            prefs[KEY_ALERT_BATTERY_OFF] = updated.alertBatteryOffEnabled
            prefs[KEY_ALERT_BATTERY_HIGH] = updated.alertBatteryHighEnabled
            prefs[KEY_ALERT_COOLANT] = updated.alertCoolantEnabled
            prefs[KEY_ALERT_COLD_THERMOSTAT] = updated.alertColdThermostatEnabled
            prefs[KEY_ALERT_OIL] = updated.alertOilEnabled
            prefs[KEY_ALERT_FUEL_TRIM] = updated.alertFuelTrimEnabled
            prefs[KEY_ALERT_INTAKE_HOT] = updated.alertIntakeHotEnabled
            prefs[KEY_ALERT_RPM_HIGH] = updated.alertRpmHighEnabled
            prefs[KEY_MAP_OFFLINE_ONLY] = updated.mapOfflineOnlyMode
            updated.mapUsbTreeUri?.let { prefs[KEY_MAP_USB_TREE_URI] = it } ?: prefs.remove(KEY_MAP_USB_TREE_URI)
            prefs[KEY_S1_KIND] = updated.shortcut1.kind.name
            prefs[KEY_S1_LABEL] = updated.shortcut1.customLabel
            updated.shortcut1.targetPackageName?.let { prefs[KEY_S1_PACKAGE] = it } ?: prefs.remove(KEY_S1_PACKAGE)
            prefs[KEY_S2_KIND] = updated.shortcut2.kind.name
            prefs[KEY_S2_LABEL] = updated.shortcut2.customLabel
            updated.shortcut2.targetPackageName?.let { prefs[KEY_S2_PACKAGE] = it } ?: prefs.remove(KEY_S2_PACKAGE)
            prefs[KEY_S3_KIND] = updated.shortcut3.kind.name
            prefs[KEY_S3_LABEL] = updated.shortcut3.customLabel
            updated.shortcut3.targetPackageName?.let { prefs[KEY_S3_PACKAGE] = it } ?: prefs.remove(KEY_S3_PACKAGE)
            prefs[KEY_S4_KIND] = updated.shortcut4.kind.name
            prefs[KEY_S4_LABEL] = updated.shortcut4.customLabel
            updated.shortcut4.targetPackageName?.let { prefs[KEY_S4_PACKAGE] = it } ?: prefs.remove(KEY_S4_PACKAGE)
            prefs[KEY_FAST_STARTUP] = updated.fastStartup
            prefs[KEY_AUTO_START_BOOT] = updated.autoStartOnBoot
            prefs[KEY_KEEP_SCREEN_ON] = updated.keepScreenOn
            prefs[KEY_LOCK_LANDSCAPE] = updated.lockLandscape
            prefs[KEY_AUDIO_FEEDBACK] = updated.audioFeedbackEnabled
            prefs[KEY_UPDATE_REPO_SLUG] = updated.updateRepoSlug.trim()
        }
    }

    override suspend fun resetDefaults() {
        dataStore.edit { it.clear() }
        playbackDataStore.edit { it.clear() }
    }

    override suspend fun savePlaybackState(
        trackPath: String,
        positionMs: Long,
        volume: Float,
        muted: Boolean,
        repeatMode: RepeatMode
    ) {
        playbackDataStore.edit { prefs ->
            prefs[KEY_LAST_TRACK_PATH] = trackPath
            prefs[KEY_LAST_POSITION_MS] = positionMs
            prefs[KEY_VOLUME] = volume
            prefs[KEY_MUTED] = muted
            prefs[KEY_REPEAT_MODE] = repeatMode.name
        }
    }

    private fun decodeSettings(prefs: Preferences): LauncherSettings = LauncherSettings(
        themeMode = enumOrDefault(prefs[KEY_THEME_MODE], ThemeMode.DARK),
        wallpaperVariant = enumOrDefault(prefs[KEY_WALLPAPER_VARIANT], WallpaperVariant.STUDIO),
        pureBlackBackground = prefs[KEY_PURE_BLACK] ?: false,
        accentIntensity = enumOrDefault(prefs[KEY_ACCENT_INTENSITY], AccentIntensity.BALANCED),
        interfaceBrightness = prefs[KEY_BRIGHTNESS] ?: 1.0f,
        fontScale = enumOrDefault(prefs[KEY_FONT_SCALE], FontScalePreset.STANDARD),
        showAlbumArt = prefs[KEY_SHOW_ALBUM_ART] ?: true,
        autoNightMode = prefs[KEY_AUTO_NIGHT_MODE] ?: false,
        resumeLastTrack = prefs[KEY_RESUME_LAST_TRACK] ?: true,
        autoPlayOnStart = prefs[KEY_AUTO_PLAY_START] ?: false,
        defaultRepeatMode = enumOrDefault(prefs[KEY_REPEAT_MODE], RepeatMode.ALL),
        initialVolume = prefs[KEY_INITIAL_VOLUME] ?: 0.70f,
        volumeNormalization = prefs[KEY_VOLUME_NORM] ?: true,
        crossfadeSeconds = (prefs[KEY_CROSSFADE_SECONDS] ?: LauncherSettings.DEFAULT_CROSSFADE_SECONDS)
            .coerceIn(LauncherSettings.MIN_CROSSFADE_SECONDS, LauncherSettings.MAX_CROSSFADE_SECONDS),
        eqSettings = AudioEqSettings(
            enabled = prefs[KEY_EQ_ENABLED] ?: true,
            preset = enumOrDefault(prefs[KEY_EQ_PRESET], EqPreset.FLAT),
            bandLevelsMb = AudioEqSettings.decodeBandLevels(prefs[KEY_EQ_BAND_LEVELS]),
            bassBoostStrength = (prefs[KEY_EQ_BASS_BOOST] ?: 0)
                .coerceIn(0, AudioEqSettings.MAX_EFFECT_STRENGTH),
            virtualizerStrength = (prefs[KEY_EQ_VIRTUALIZER] ?: 0)
                .coerceIn(0, AudioEqSettings.MAX_EFFECT_STRENGTH),
            loudnessGainMb = (prefs[KEY_EQ_LOUDNESS_MB] ?: 0)
                .coerceIn(0, AudioEqSettings.MAX_LOUDNESS_GAIN_MB),
            audioBalance = (prefs[KEY_EQ_BALANCE] ?: 0f).coerceIn(-1f, 1f)
        ),
        usbTreeUri = prefs[KEY_USB_TREE_URI],
        speedUnit = enumOrDefault(prefs[KEY_SPEED_UNIT], SpeedUnit.KMH),
        consumptionUnit = enumOrDefault(prefs[KEY_CONSUMPTION_UNIT], ConsumptionUnit.KM_PER_L),
        showRpmGauge = prefs[KEY_SHOW_RPM] ?: true,
        showEngineTemp = prefs[KEY_SHOW_TEMP] ?: true,
        telemetrySource = enumOrDefault(prefs[KEY_TELEMETRY_SOURCE], TelemetrySourceType.REAL_OBD2),
        useGpsSpeedFallback = prefs[KEY_GPS_SPEED_FALLBACK] ?: true,
        obdBluetoothMac = prefs[KEY_OBD_MAC] ?: LauncherSettings.DEFAULT_OBD_MAC,
        rpmCalibrationFactor = prefs[KEY_RPM_CALIBRATION] ?: 1.0f,
        speedCalibrationFactor = prefs[KEY_SPEED_CALIBRATION] ?: 1.0f,
        alertsEnabled = prefs[KEY_ALERTS_ENABLED] ?: true,
        fuelAlertWarningPercent = (prefs[KEY_FUEL_ALERT_WARNING_PCT] ?: LauncherSettings.DEFAULT_FUEL_ALERT_WARNING_PERCENT)
            .coerceIn(LauncherSettings.MIN_FUEL_WARNING_PERCENT, LauncherSettings.MAX_FUEL_WARNING_PERCENT),
        fuelAlertCriticalPercent = run {
            val warn = (prefs[KEY_FUEL_ALERT_WARNING_PCT] ?: LauncherSettings.DEFAULT_FUEL_ALERT_WARNING_PERCENT)
                .coerceIn(LauncherSettings.MIN_FUEL_WARNING_PERCENT, LauncherSettings.MAX_FUEL_WARNING_PERCENT)
            (prefs[KEY_FUEL_ALERT_CRITICAL_PCT] ?: LauncherSettings.DEFAULT_FUEL_ALERT_CRITICAL_PERCENT)
                .coerceIn(
                    LauncherSettings.MIN_FUEL_CRITICAL_PERCENT,
                    (warn - 1).coerceAtLeast(LauncherSettings.MIN_FUEL_CRITICAL_PERCENT)
                )
        },
        alertMilEnabled = prefs[KEY_ALERT_MIL_ENABLED] ?: true,
        alertBatteryCriticalRunningEnabled = prefs[KEY_ALERT_BATTERY_CRIT_RUN] ?: true,
        alertBatteryOffEnabled = prefs[KEY_ALERT_BATTERY_OFF] ?: false,
        alertBatteryHighEnabled = prefs[KEY_ALERT_BATTERY_HIGH] ?: false,
        alertCoolantEnabled = prefs[KEY_ALERT_COOLANT] ?: true,
        alertColdThermostatEnabled = prefs[KEY_ALERT_COLD_THERMOSTAT] ?: true,
        alertOilEnabled = prefs[KEY_ALERT_OIL] ?: true,
        alertFuelTrimEnabled = prefs[KEY_ALERT_FUEL_TRIM] ?: true,
        alertIntakeHotEnabled = prefs[KEY_ALERT_INTAKE_HOT] ?: true,
        alertRpmHighEnabled = prefs[KEY_ALERT_RPM_HIGH] ?: true,
        mapOfflineOnlyMode = prefs[KEY_MAP_OFFLINE_ONLY] ?: false,
        mapUsbTreeUri = prefs[KEY_MAP_USB_TREE_URI],
        shortcut1 = ShortcutConfig(
            slot = ShortcutSlot.SHORTCUT_1,
            kind = enumOrDefault(prefs[KEY_S1_KIND], ShortcutKind.TELEMETRY),
            customLabel = prefs[KEY_S1_LABEL] ?: "TELEMETRIA",
            targetPackageName = prefs[KEY_S1_PACKAGE]
        ),
        shortcut2 = ShortcutConfig(
            slot = ShortcutSlot.SHORTCUT_2,
            kind = enumOrDefault(prefs[KEY_S2_KIND], ShortcutKind.PLAYER),
            customLabel = prefs[KEY_S2_LABEL] ?: "PLAYER",
            targetPackageName = prefs[KEY_S2_PACKAGE]
        ),
        shortcut3 = ShortcutConfig(
            slot = ShortcutSlot.SHORTCUT_3,
            kind = enumOrDefault(prefs[KEY_S3_KIND], ShortcutKind.UNASSIGNED),
            customLabel = prefs[KEY_S3_LABEL] ?: ShortcutSlot.SHORTCUT_3.defaultLabel,
            targetPackageName = prefs[KEY_S3_PACKAGE]
        ),
        shortcut4 = ShortcutConfig(
            slot = ShortcutSlot.SHORTCUT_4,
            kind = enumOrDefault(prefs[KEY_S4_KIND], ShortcutKind.UNASSIGNED),
            customLabel = prefs[KEY_S4_LABEL] ?: ShortcutSlot.SHORTCUT_4.defaultLabel,
            targetPackageName = prefs[KEY_S4_PACKAGE]
        ),
        fastStartup = prefs[KEY_FAST_STARTUP] ?: true,
        autoStartOnBoot = prefs[KEY_AUTO_START_BOOT] ?: true,
        keepScreenOn = prefs[KEY_KEEP_SCREEN_ON] ?: true,
        lockLandscape = prefs[KEY_LOCK_LANDSCAPE] ?: true,
        audioFeedbackEnabled = prefs[KEY_AUDIO_FEEDBACK] ?: false,
        updateRepoSlug = prefs[KEY_UPDATE_REPO_SLUG]
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: LauncherSettings.DEFAULT_UPDATE_REPO_SLUG
    )

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_WALLPAPER_VARIANT = stringPreferencesKey("wallpaper_variant")
        private val KEY_PURE_BLACK = booleanPreferencesKey("pure_black")
        private val KEY_ACCENT_INTENSITY = stringPreferencesKey("accent_intensity")
        private val KEY_BRIGHTNESS = floatPreferencesKey("brightness")
        private val KEY_FONT_SCALE = stringPreferencesKey("font_scale")
        private val KEY_SHOW_ALBUM_ART = booleanPreferencesKey("show_album_art")
        private val KEY_AUTO_NIGHT_MODE = booleanPreferencesKey("auto_night_mode")
        private val KEY_RESUME_LAST_TRACK = booleanPreferencesKey("resume_last_track")
        private val KEY_AUTO_PLAY_START = booleanPreferencesKey("auto_play_start")
        private val KEY_REPEAT_MODE = stringPreferencesKey("repeat_mode_v2")
        private val KEY_INITIAL_VOLUME = floatPreferencesKey("initial_volume")
        private val KEY_VOLUME_NORM = booleanPreferencesKey("volume_norm")
        private val KEY_CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        private val KEY_EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        private val KEY_EQ_PRESET = stringPreferencesKey("eq_preset")
        private val KEY_EQ_BAND_LEVELS = stringPreferencesKey("eq_band_levels_mb")
        private val KEY_EQ_BASS_BOOST = intPreferencesKey("eq_bass_boost")
        private val KEY_EQ_VIRTUALIZER = intPreferencesKey("eq_virtualizer")
        private val KEY_EQ_LOUDNESS_MB = intPreferencesKey("eq_loudness_mb")
        private val KEY_EQ_BALANCE = floatPreferencesKey("eq_balance")
        private val KEY_USB_TREE_URI = stringPreferencesKey("usb_tree_uri")
        private val KEY_SPEED_UNIT = stringPreferencesKey("speed_unit")
        private val KEY_CONSUMPTION_UNIT = stringPreferencesKey("consumption_unit")
        private val KEY_SHOW_RPM = booleanPreferencesKey("show_rpm")
        private val KEY_SHOW_TEMP = booleanPreferencesKey("show_temp")
        private val KEY_TELEMETRY_SOURCE = stringPreferencesKey("telemetry_source")
        private val KEY_GPS_SPEED_FALLBACK = booleanPreferencesKey("gps_speed_fallback")
        private val KEY_OBD_MAC = stringPreferencesKey("obd_mac")
        private val KEY_RPM_CALIBRATION = floatPreferencesKey("rpm_calibration")
        private val KEY_SPEED_CALIBRATION = floatPreferencesKey("speed_calibration")
        private val KEY_S1_KIND = stringPreferencesKey("s1_kind")
        private val KEY_S1_LABEL = stringPreferencesKey("s1_label")
        private val KEY_S1_PACKAGE = stringPreferencesKey("s1_package")
        private val KEY_S2_KIND = stringPreferencesKey("s2_kind")
        private val KEY_S2_LABEL = stringPreferencesKey("s2_label")
        private val KEY_S2_PACKAGE = stringPreferencesKey("s2_package")
        private val KEY_S3_KIND = stringPreferencesKey("s3_kind")
        private val KEY_S3_LABEL = stringPreferencesKey("s3_label")
        private val KEY_S3_PACKAGE = stringPreferencesKey("s3_package")
        private val KEY_S4_KIND = stringPreferencesKey("s4_kind")
        private val KEY_S4_LABEL = stringPreferencesKey("s4_label")
        private val KEY_S4_PACKAGE = stringPreferencesKey("s4_package")
        private val KEY_FAST_STARTUP = booleanPreferencesKey("fast_startup")
        private val KEY_AUTO_START_BOOT = booleanPreferencesKey("auto_start_boot")
        private val KEY_KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        private val KEY_LOCK_LANDSCAPE = booleanPreferencesKey("lock_landscape")
        private val KEY_AUDIO_FEEDBACK = booleanPreferencesKey("audio_feedback")
        private val KEY_UPDATE_REPO_SLUG = stringPreferencesKey("update_repo_slug")
        private val KEY_LAST_TRACK_PATH = stringPreferencesKey("last_track_path")
        private val KEY_LAST_POSITION_MS = longPreferencesKey("last_position_ms")
        private val KEY_VOLUME = floatPreferencesKey("volume")
        private val KEY_MUTED = booleanPreferencesKey("muted")
        private val KEY_ALERTS_ENABLED = booleanPreferencesKey("alerts_enabled")
        private val KEY_FUEL_ALERT_WARNING_PCT = intPreferencesKey("fuel_alert_warning_pct")
        private val KEY_FUEL_ALERT_CRITICAL_PCT = intPreferencesKey("fuel_alert_critical_pct")
        private val KEY_ALERT_MIL_ENABLED = booleanPreferencesKey("alert_mil_enabled")
        private val KEY_ALERT_BATTERY_CRIT_RUN = booleanPreferencesKey("alert_battery_crit_run")
        private val KEY_ALERT_BATTERY_OFF = booleanPreferencesKey("alert_battery_off")
        private val KEY_ALERT_BATTERY_HIGH = booleanPreferencesKey("alert_battery_high")
        private val KEY_ALERT_COOLANT = booleanPreferencesKey("alert_coolant")
        private val KEY_ALERT_COLD_THERMOSTAT = booleanPreferencesKey("alert_cold_thermostat")
        private val KEY_ALERT_OIL = booleanPreferencesKey("alert_oil")
        private val KEY_ALERT_FUEL_TRIM = booleanPreferencesKey("alert_fuel_trim")
        private val KEY_ALERT_INTAKE_HOT = booleanPreferencesKey("alert_intake_hot")
        private val KEY_ALERT_RPM_HIGH = booleanPreferencesKey("alert_rpm_high")
        private val KEY_MAP_OFFLINE_ONLY = booleanPreferencesKey("map_offline_only")
        private val KEY_MAP_USB_TREE_URI = stringPreferencesKey("map_usb_tree_uri")
    }
}

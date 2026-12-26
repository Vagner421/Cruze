package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.CruzeApplication
import com.example.diagnostics.DiagnosticLogEntry
import com.example.models.AppSortOrder
import com.example.models.AudioEqMath
import com.example.models.AudioEqSettings
import com.example.models.AudioTrack
import com.example.models.EqPreset
import com.example.models.EqualizerUiState
import com.example.models.FuelEconomySummary
import com.example.models.LauncherAppInfo
import com.example.models.LauncherSettings
import com.example.models.ObdConnectionDiagnostics
import com.example.models.PlayerState
import com.example.models.QuarantinedFile
import com.example.models.ResourceState
import com.example.models.ShortcutConfig
import com.example.models.ShortcutSlot
import com.example.models.TelemetrySnapshot
import com.example.models.TrackOrdering
import com.example.models.TripHistoryRecord
import com.example.music.UsbVolumeState
import com.example.shortcuts.ShortcutExecutionResult
import com.example.gps.GpsNavigationState
import com.example.gps.MapBoundingBox
import com.example.gps.OfflineDownloadState
import com.example.gps.OfflineMapManager
import com.example.gps.OfflineMapRegion
import com.example.gps.OfflineMapStorageTarget
import androidx.compose.ui.graphics.ImageBitmap
import com.example.models.WallpaperVariant
import com.example.telemetry.AlertPreferences
import com.example.telemetry.CruzeHealthAlertManager
import com.example.telemetry.VehicleAlertType
import com.example.telemetry.VehicleHealthAlert
import com.example.update.AppReleaseInfo
import com.example.update.AppUpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as CruzeApplication).container
    private val logger = container.logger
    private val settingsRepo = container.settingsRepository
    private val libraryRepo = container.musicLibraryRepository
    private val playerController = container.audioPlayerController
    private val quarantineManager = container.quarantineManager
    private val usbMonitor = container.usbStorageMonitor
    private val telemetryRepo = container.telemetryRepository
    private val tripFuelTracker = container.tripFuelTracker
    private val appsRepo = container.appDrawerRepository
    private val shortcutExecutor = container.shortcutExecutor
    private val gpsTracker = container.gpsNavigationTracker
    val offlineMapManager: OfflineMapManager = container.offlineMapManager
    private val wallpaperCache = container.wallpaperCache
    private val appUpdateManager = container.appUpdateManager

    val appUpdateState: StateFlow<AppUpdateState> = appUpdateManager.state
    val currentAppVersionName: String get() = appUpdateManager.currentVersionName
    val currentAppVersionCode: Long get() = appUpdateManager.currentVersionCode

    val settings: StateFlow<LauncherSettings> = settingsRepo.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LauncherSettings()
    )

    val playerState: StateFlow<PlayerState> = playerController.playerState
    val equalizerState: StateFlow<EqualizerUiState> = playerController.equalizerState

    val libraryScanState: StateFlow<ResourceState<List<AudioTrack>>> = libraryRepo.libraryState

    val tracks: StateFlow<List<AudioTrack>> = libraryRepo.observeTracks()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val usbState: StateFlow<UsbVolumeState> = usbMonitor.usbState

    val telemetrySnapshot: StateFlow<TelemetrySnapshot> = telemetryRepo.snapshot
    val telemetryState: StateFlow<ResourceState<TelemetrySnapshot>> = telemetryRepo.telemetryState
    val obdDiagnostics: StateFlow<ObdConnectionDiagnostics> = telemetryRepo.obdDiagnostics
    val fuelEconomySummary: StateFlow<FuelEconomySummary> = tripFuelTracker.summary
    val tripHistory: StateFlow<List<TripHistoryRecord>> = tripFuelTracker.trips

    private val alertManager = CruzeHealthAlertManager()
    private val _visibleVehicleAlerts = MutableStateFlow<List<VehicleHealthAlert>>(emptyList())
    val visibleVehicleAlerts: StateFlow<List<VehicleHealthAlert>> = _visibleVehicleAlerts.asStateFlow()

    val gpsNavigationState: StateFlow<GpsNavigationState> = gpsTracker.state
    val offlineMapRegions: StateFlow<List<OfflineMapRegion>> = offlineMapManager.regions
    val offlineDownloadState: StateFlow<OfflineDownloadState> = offlineMapManager.downloadState

    val quarantinedFiles: StateFlow<List<QuarantinedFile>> = quarantineManager.quarantinedFiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _appSortOrder = MutableStateFlow(AppSortOrder.PINNED_FIRST)
    val appSortOrder: StateFlow<AppSortOrder> = _appSortOrder.asStateFlow()

    private val _showHiddenApps = MutableStateFlow(false)
    val showHiddenApps: StateFlow<Boolean> = _showHiddenApps.asStateFlow()

    val installedApps: StateFlow<List<LauncherAppInfo>> = combine(
        _appSortOrder,
        _showHiddenApps
    ) { sort, includeHidden -> sort to includeHidden }
        .flatMapLatest { (sort, includeHidden) ->
            appsRepo.observeApps(sort, includeHidden)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = logger.entries

    private val _hasStoragePermission = MutableStateFlow(false)
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    private val _uiFeedback = MutableStateFlow<String?>(null)
    val uiFeedback: StateFlow<String?> = _uiFeedback.asStateFlow()

    private val _showAudioControlModal = MutableStateFlow(false)
    val showAudioControlModal: StateFlow<Boolean> = _showAudioControlModal.asStateFlow()

    private var initialRestoreDone = false
    private var eqPersistJob: Job? = null

    init {
        usbMonitor.startObserving()
        viewModelScope.launch {
            var lastMapUsbUri: String? = null
            var initialized = false
            settings.collect { currentSettings ->
                telemetryRepo.applySettings(currentSettings)
                _visibleVehicleAlerts.value = alertManager.updatePreferences(
                    AlertPreferences.fromSettings(currentSettings)
                )
                if (!initialized || lastMapUsbUri != currentSettings.mapUsbTreeUri) {
                    initialized = true
                    lastMapUsbUri = currentSettings.mapUsbTreeUri
                    offlineMapManager.onEnvironmentChanged(
                        usbMonitor.usbState.value,
                        currentSettings.mapUsbTreeUri
                    )
                }
            }
        }
        viewModelScope.launch(Dispatchers.Default) {
            telemetryRepo.snapshot.collect { snap ->
                _visibleVehicleAlerts.value = alertManager.evaluate(
                    snapshot = snap,
                    preferences = AlertPreferences.fromSettings(settings.value)
                )
            }
        }
        viewModelScope.launch {
            var lastPaths: List<String>? = null
            usbMonitor.usbState.collect { usb ->
                offlineMapManager.onEnvironmentChanged(usb, settings.value.mapUsbTreeUri)
                if (lastPaths != null && lastPaths != usb.allMountPaths) {
                    scanLibrary()
                }
                lastPaths = usb.allMountPaths
            }
        }
        viewModelScope.launch {
            appsRepo.refreshInstalledApps()
        }
        viewModelScope.launch {
            combine(tracks, settings) { trackList, cfg -> trackList to cfg }
                .collect { (trackList, cfg) ->
                    if (!initialRestoreDone && trackList.isNotEmpty()) {
                        initialRestoreDone = true
                        restoreSavedPlayback(trackList, cfg)
                    } else if (initialRestoreDone) {
                        val currentTrack = playerState.value.currentTrack
                        if (currentTrack == null && trackList.isNotEmpty()) {
                            val firstTrack = TrackOrdering.sortNaturallyByFileName(trackList)
                                .firstOrNull { !it.isCorrupted } ?: trackList.first()
                            val folderQueue = TrackOrdering.folderQueueFor(trackList, firstTrack)
                            playerController.setQueue(folderQueue, firstTrack, 0L, autoPlay = false)
                        } else if (trackList.isEmpty() && currentTrack != null) {
                            playerController.setQueue(emptyList())
                        }
                    }
                }
        }
    }

    private suspend fun restoreSavedPlayback(trackList: List<AudioTrack>, cfg: LauncherSettings) {
        val persisted = settingsRepo.playbackState.first()
        val matched = if (cfg.resumeLastTrack && persisted.lastTrackPath.isNotBlank()) {
            trackList.firstOrNull { it.filePath == persisted.lastTrackPath }
        } else {
            null
        } ?: TrackOrdering.sortNaturallyByFileName(trackList).firstOrNull { !it.isCorrupted }
            ?: trackList.firstOrNull()

        val startPos = if (matched != null && matched.filePath == persisted.lastTrackPath && cfg.resumeLastTrack) {
            persisted.lastPositionMs
        } else {
            0L
        }

        val folderQueue = if (matched != null) {
            TrackOrdering.folderQueueFor(trackList, matched)
        } else {
            emptyList()
        }

        playerController.setVolume(if (persisted.volume > 0f) persisted.volume else cfg.initialVolume)
        playerController.setQueue(
            tracks = folderQueue,
            startTrack = matched,
            initialPositionMs = startPos,
            autoPlay = cfg.autoPlayOnStart
        )
    }

    fun onStoragePermissionChanged(granted: Boolean) {
        _hasStoragePermission.value = granted
        scanLibrary()
    }

    fun onTelemetryPermissionsUpdated() {
        telemetryRepo.onPermissionsUpdated()
        gpsTracker.refreshConnectivityAndStatus()
        if (gpsMapScreenActive && gpsTracker.hasLocationPermission()) {
            gpsTracker.start()
        }
    }

    private var gpsMapScreenActive = false

    fun onGpsMapEntered() {
        gpsMapScreenActive = true
        gpsTracker.start()
    }

    fun onGpsMapExited() {
        gpsMapScreenActive = false
        gpsTracker.stop()
    }

    fun startOfflineMapDownload(
        name: String,
        box: MapBoundingBox,
        storageTarget: OfflineMapStorageTarget
    ) {
        offlineMapManager.startDownloadVisibleArea(
            rawName = name,
            box = box,
            storageTarget = storageTarget,
            usbState = usbState.value,
            mapUsbTreeUri = settings.value.mapUsbTreeUri
        )
    }

    fun setMapUsbTreeUri(uriString: String) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(mapUsbTreeUri = uriString) }
            offlineMapManager.onEnvironmentChanged(usbMonitor.usbState.value, uriString)
            showFeedback("Pasta USB autorizada para mapas offline")
        }
    }

    fun cancelOfflineMapDownload() {
        offlineMapManager.cancelDownload()
    }

    fun clearOfflineDownloadStatus() {
        offlineMapManager.clearDownloadStatus()
    }

    fun deleteOfflineMapRegion(regionId: String) {
        offlineMapManager.deleteRegion(regionId)
        showFeedback("Mapa offline removido")
    }

    fun onAppForegrounded() {
        playerController.setAppInBackground(false)
        telemetryRepo.ensureAutoConnectActive()
        playerController.onScreenInteractiveCheck()
    }

    fun onAppBackgrounded() {
        playerController.setAppInBackground(true)
        telemetryRepo.setAppInBackground(true)
        gpsTracker.stop()
    }

    fun scanLibrary() {
        viewModelScope.launch {
            usbMonitor.refreshUsbVolumes()
            libraryRepo.scanIncremental(
                hasPermission = _hasStoragePermission.value,
                usbMountPaths = usbMonitor.usbState.value.allMountPaths,
                usbTreeUri = settings.value.usbTreeUri
            )
        }
    }

    fun setUsbTreeUri(uriString: String) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(usbTreeUri = uriString) }
            showFeedback("Pendrive USB autorizado. Indexando músicas…")
            libraryRepo.scanIncremental(
                hasPermission = _hasStoragePermission.value,
                usbMountPaths = usbMonitor.usbState.value.allMountPaths,
                usbTreeUri = uriString
            )
        }
    }

    // Player Actions
    fun togglePlayPause() = playerController.togglePlayPause()
    fun playTrack(track: AudioTrack, queueOverride: List<AudioTrack>? = null) {
        if (queueOverride != null) {
            val cleanQueue = queueOverride.filterNot { it.isCorrupted }.ifEmpty { queueOverride }
            playerController.setQueue(cleanQueue, track, 0L, autoPlay = true)
        } else {
            val currentQueue = playerState.value.queue
            if (currentQueue.any { it.filePath == track.filePath }) {
                playerController.playTrack(track, 0L)
            } else {
                val folderQueue = TrackOrdering.folderQueueFor(tracks.value, track)
                playerController.setQueue(folderQueue, track, 0L, autoPlay = true)
            }
        }
    }

    fun seekTo(ms: Long) = playerController.seekTo(ms)
    fun nextTrack() = playerController.nextTrack()
    fun previousTrack() = playerController.previousTrack()
    fun cycleRepeatMode() = playerController.cycleRepeatMode()
    fun setVolume(volume: Float) = playerController.setVolume(volume)
    fun toggleMute() = playerController.toggleMute()

    fun clearPlayerBanner() = playerController.clearErrorBanner()

    // Equalizer (aplica imediatamente no AudioFX + salva automaticamente com debounce curto)
    fun setEqEnabled(enabled: Boolean) {
        updateEq { it.copy(enabled = enabled) }
    }

    fun selectEqPreset(preset: EqPreset) {
        val current = equalizerState.value
        val newBands = AudioEqMath.presetBandLevelsMb(preset, current.bands)
        val suggestedBass = if (preset == EqPreset.FLAT) 0 else AudioEqMath.presetDefaultBassBoost(preset)
        updateEq {
            it.copy(
                preset = preset,
                bandLevelsMb = newBands,
                bassBoostStrength = if (preset == EqPreset.CUSTOM) it.bassBoostStrength else suggestedBass
            )
        }
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) {
        val current = equalizerState.value
        val bands = current.bands
        if (bandIndex !in bands.indices) return
        val clamped = levelMb.coerceIn(bands[bandIndex].minLevelMb, bands[bandIndex].maxLevelMb)
        val baseLevels = if (current.settings.bandLevelsMb.size == bands.size) {
            current.settings.bandLevelsMb
        } else {
            bands.map { it.currentLevelMb }
        }
        val updatedLevels = baseLevels.toMutableList().apply { this[bandIndex] = clamped }
        updateEq {
            it.copy(
                preset = EqPreset.CUSTOM,
                bandLevelsMb = updatedLevels
            )
        }
    }

    fun setBassBoostStrength(strength: Int) {
        updateEq { it.copy(bassBoostStrength = strength.coerceIn(0, AudioEqSettings.MAX_EFFECT_STRENGTH)) }
    }

    fun setVirtualizerStrength(strength: Int) {
        updateEq { it.copy(virtualizerStrength = strength.coerceIn(0, AudioEqSettings.MAX_EFFECT_STRENGTH)) }
    }

    fun setLoudnessGainMb(gainMb: Int) {
        updateEq { it.copy(loudnessGainMb = gainMb.coerceIn(0, AudioEqSettings.MAX_LOUDNESS_GAIN_MB)) }
    }

    fun setAudioBalance(balance: Float) {
        updateEq { it.copy(audioBalance = balance.coerceIn(-1f, 1f)) }
    }

    fun resetEqFlat() {
        val bandCount = equalizerState.value.bands.size
        val flat = AudioEqSettings.flat(bandCount)
        playerController.applyEqSettings(flat)
        eqPersistJob?.cancel()
        eqPersistJob = viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(eqSettings = flat) }
        }
        showFeedback("Equalizador zerado (Flat)")
    }

    private fun updateEq(transform: (AudioEqSettings) -> AudioEqSettings) {
        val next = transform(equalizerState.value.settings).normalized()
        playerController.applyEqSettings(next)
        eqPersistJob?.cancel()
        eqPersistJob = viewModelScope.launch {
            delay(180L)
            settingsRepo.updateSettings { it.copy(eqSettings = next) }
        }
    }

    fun getCachedAlbumArt(track: AudioTrack): Bitmap? = libraryRepo.getCachedAlbumArt(track)
    suspend fun loadAlbumArt(track: AudioTrack): Bitmap? = libraryRepo.loadAlbumArt(track)

    fun getCachedWallpaper(variant: WallpaperVariant): ImageBitmap? = wallpaperCache.getCached(variant)
    suspend fun loadWallpaper(variant: WallpaperVariant): ImageBitmap? = wallpaperCache.load(variant)

    // Quarantine
    fun quarantineTrack(track: AudioTrack, reason: String = "Arquivo marcado para revisão") {
        viewModelScope.launch {
            val res = quarantineManager.moveToQuarantine(track.filePath, reason)
            showFeedback(
                res.fold(
                    onSuccess = { "Movido para quarentena: ${it.fileName}" },
                    onFailure = { it.message ?: "Não foi possível mover arquivo" }
                )
            )
            scanLibrary()
        }
    }

    fun restoreFromQuarantine(id: Long) {
        viewModelScope.launch {
            val res = quarantineManager.restoreFromQuarantine(id)
            showFeedback(
                res.fold(
                    onSuccess = { "Arquivo restaurado com sucesso" },
                    onFailure = { it.message ?: "Erro ao restaurar arquivo" }
                )
            )
            scanLibrary()
        }
    }

    fun deleteFromQuarantine(id: Long) {
        viewModelScope.launch {
            val res = quarantineManager.permanentlyDelete(id)
            showFeedback(
                res.fold(
                    onSuccess = { "Arquivo excluído permanentemente" },
                    onFailure = { it.message ?: "Erro ao excluir arquivo" }
                )
            )
        }
    }

    // Telemetry & OBD-II
    fun refreshTelemetry() = telemetryRepo.refreshSensorConnection()
    fun refreshObdDiagnostics() = telemetryRepo.refreshDiagnostics()
    fun dismissVehicleAlert(type: VehicleAlertType) {
        _visibleVehicleAlerts.value = alertManager.dismiss(type)
    }

    fun restoreDismissedVehicleAlerts() {
        _visibleVehicleAlerts.value = alertManager.clearDismissed()
        showFeedback("Avisos fechados reexibidos")
    }

    fun updateObdTargetMac(mac: String) {
        val cleaned = mac.trim().uppercase()
        if (cleaned.isNotBlank()) {
            viewModelScope.launch {
                settingsRepo.updateSettings { it.copy(obdBluetoothMac = cleaned) }
                showFeedback("MAC OBD-II atualizado para $cleaned")
            }
        }
    }

    // Consumo de combustível & Histórico de viagens
    fun saveCurrentTrip() {
        viewModelScope.launch {
            val saved = tripFuelTracker.saveCurrentTrip(wasAutoSaved = false)
            showFeedback(
                if (saved) {
                    "Viagem salva no histórico"
                } else {
                    "Rode ao menos 50 m para salvar a viagem"
                }
            )
        }
    }

    fun resetCurrentTrip() {
        viewModelScope.launch {
            tripFuelTracker.resetCurrentTrip()
            showFeedback("Viagem atual zerada")
        }
    }

    fun resetOverallConsumption(alsoClearHistory: Boolean = false) {
        viewModelScope.launch {
            tripFuelTracker.resetOverallConsumption(alsoClearHistory)
            showFeedback(
                if (alsoClearHistory) {
                    "Consumo geral e histórico zerados"
                } else {
                    "Consumo geral zerado"
                }
            )
        }
    }

    fun deleteTripRecord(id: Long) {
        viewModelScope.launch {
            tripFuelTracker.deleteTrip(id)
            showFeedback("Viagem removida do histórico")
        }
    }

    // Apps Drawer
    fun setAppSortOrder(order: AppSortOrder) {
        _appSortOrder.value = order
    }

    fun toggleShowHiddenApps() {
        _showHiddenApps.value = !_showHiddenApps.value
    }

    fun refreshApps() {
        viewModelScope.launch { appsRepo.refreshInstalledApps() }
    }

    fun toggleAppPinned(app: LauncherAppInfo) {
        viewModelScope.launch { appsRepo.setPinned(app.packageName, !app.isPinned) }
    }

    fun toggleAppHidden(app: LauncherAppInfo) {
        viewModelScope.launch { appsRepo.setHidden(app.packageName, !app.isHidden) }
    }

    fun launchApp(packageName: String) {
        viewModelScope.launch {
            val res = appsRepo.launchExternalApp(packageName)
            if (res.isFailure) {
                showFeedback("Aplicativo não instalado ou indisponível")
            }
        }
    }

    fun loadAppIcon(packageName: String): Drawable? = appsRepo.loadAppIconDrawable(packageName)
    suspend fun loadAppIconBitmap(packageName: String): Bitmap? = appsRepo.loadAppIconBitmap(packageName)

    // Shortcuts
    fun executeShortcut(slot: ShortcutSlot, onNavigate: (String) -> Unit) {
        val shortcut = settings.value.shortcutFor(slot)
        val result = shortcutExecutor.execute(shortcut) { pkg ->
            val intent = getApplication<Application>().packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                launchApp(pkg)
                true
            } else {
                false
            }
        }
        when (result) {
            is ShortcutExecutionResult.NavigateTo -> onNavigate(result.route)
            is ShortcutExecutionResult.ToggleMute -> toggleMute()
            is ShortcutExecutionResult.OpenAudioControl -> _showAudioControlModal.value = true
            is ShortcutExecutionResult.FeedbackMessage -> showFeedback(result.message)
        }
    }

    fun saveShortcut(config: ShortcutConfig) {
        viewModelScope.launch {
            settingsRepo.updateSettings { current ->
                when (config.slot) {
                    ShortcutSlot.SHORTCUT_1 -> current.copy(shortcut1 = config)
                    ShortcutSlot.SHORTCUT_2 -> current.copy(shortcut2 = config)
                    ShortcutSlot.SHORTCUT_3 -> current.copy(shortcut3 = config)
                    ShortcutSlot.SHORTCUT_4 -> current.copy(shortcut4 = config)
                }
            }
            showFeedback("${config.slot.defaultLabel} atualizado")
        }
    }

    fun dismissAudioControlModal() {
        _showAudioControlModal.value = false
    }

    // Settings
    fun updateSettings(transform: (LauncherSettings) -> LauncherSettings) {
        viewModelScope.launch { settingsRepo.updateSettings(transform) }
    }

    fun cycleWallpaper() {
        viewModelScope.launch {
            val next = settings.value.wallpaperVariant.next()
            settingsRepo.updateSettings { it.copy(wallpaperVariant = next) }
            showFeedback("Wallpaper: ${next.label}")
        }
    }

    fun resetSettings() {
        viewModelScope.launch {
            settingsRepo.resetDefaults()
            showFeedback("Configurações padrão restauradas")
        }
    }

    fun exportLogsText(): String = logger.exportLogsText()
    fun clearLogs() = logger.clear()

    fun getRecoveryCount(): Int = container.crashRecoveryManager.getRecoveryCount()

    // Atualização manual via GitHub Releases
    fun checkForAppUpdate(repoSlug: String) {
        val trimmed = repoSlug.trim()
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(updateRepoSlug = trimmed) }
        }
        appUpdateManager.checkForUpdate(trimmed)
    }

    fun downloadAndInstallUpdate(info: AppReleaseInfo) {
        appUpdateManager.downloadAndInstall(info)
    }

    fun installPendingUpdate() {
        appUpdateManager.installPendingApk()
    }

    fun openInstallPermissionSettings() {
        appUpdateManager.openInstallPermissionSettings()
    }

    fun cancelAppUpdateDownload() {
        appUpdateManager.cancelDownload()
    }

    fun dismissAppUpdateState() {
        appUpdateManager.dismissState()
    }

    fun showFeedback(message: String) {
        _uiFeedback.value = message
    }

    fun clearFeedback() {
        _uiFeedback.value = null
    }

    override fun onCleared() {
        super.onCleared()
        usbMonitor.stopObserving()
        telemetryRepo.stop()
        gpsTracker.stop()
        playerController.release()
        container.crashRecoveryManager.markCleanShutdown()
    }
}

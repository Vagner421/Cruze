package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.apps.AppsDrawerScreen
import com.example.gps.GpsMapScreen
import com.example.models.LauncherSettings
import com.example.models.TelemetryCategory
import com.example.music.EqualizerScreen
import com.example.music.FullPlayerScreen
import com.example.music.MusicLibraryScreen
import com.example.music.QuarantineScreen
import com.example.navigation.CruzeRoutes
import com.example.settings.SettingsCategory
import com.example.settings.SettingsScreen
import com.example.telemetry.ObdConfigScreen
import com.example.telemetry.TelemetryScreen
import com.example.telemetry.VehicleAlertTarget
import com.example.theme.CruzeLauncherTheme
import com.example.theme.HomeWallpaperCache
import com.example.theme.LocalCruzeTokens
import com.example.ui.HomeScreen
import com.example.ui.MainViewModel
import com.example.ui.components.BottomNavBar
import com.example.ui.components.TopStatusBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Calendar

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var homeReturnTrigger by mutableIntStateOf(0)

    private fun requestReturnToHome() {
        viewModel.dismissAudioControlModal()
        homeReturnTrigger++
    }

    public override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) {
            requestReturnToHome()
        } else {
            setIntent(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureImmersiveSystemBars()

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            LaunchedEffect(settings.keepScreenOn) {
                if (settings.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(settings.lockLandscape) {
                requestedOrientation = if (settings.lockLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }

            val audioPermission = remember {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_AUDIO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
            }

            val context = LocalContext.current

            val audioPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                viewModel.onStoragePermissionChanged(granted)
            }

            val telemetryPermissionsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                if (audioPermission in results) {
                    viewModel.onStoragePermissionChanged(results[audioPermission] == true)
                }
                viewModel.onTelemetryPermissionsUpdated()
            }

            val usbFolderLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { treeUri ->
                if (treeUri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            treeUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    viewModel.setUsbTreeUri(treeUri.toString())
                }
            }

            val mapUsbFolderLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { treeUri ->
                if (treeUri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            treeUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    viewModel.setMapUsbTreeUri(treeUri.toString())
                }
            }

            LaunchedEffect(Unit) {
                val audioGranted = ContextCompat.checkSelfPermission(
                    context,
                    audioPermission
                ) == PackageManager.PERMISSION_GRANTED
                viewModel.onStoragePermissionChanged(audioGranted)

                val requiredPermissions = buildList {
                    if (!audioGranted) add(audioPermission)
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        if (ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.BLUETOOTH_CONNECT
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            add(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                        if (ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.BLUETOOTH_SCAN
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            add(Manifest.permission.BLUETOOTH_SCAN)
                        }
                    }
                }
                if (requiredPermissions.isNotEmpty()) {
                    telemetryPermissionsLauncher.launch(requiredPermissions.toTypedArray())
                } else {
                    viewModel.onTelemetryPermissionsUpdated()
                }
            }

            val isNight = remember {
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                hour >= 18 || hour < 6
            }

            CruzeLauncherTheme(settings = settings, isNightHours = isNight) {
                val tokens = LocalCruzeTokens.current
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route ?: CruzeRoutes.HOME

                fun navigateToHomeRoot() {
                    viewModel.dismissAudioControlModal()
                    val popped = navController.popBackStack(CruzeRoutes.HOME, inclusive = false)
                    if (!popped && navController.currentDestination?.route != CruzeRoutes.HOME) {
                        navController.navigate(CruzeRoutes.HOME) {
                            popUpTo(navController.graph.findStartDestination().id) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }

                fun navigateRootTab(route: String) {
                    if (route == CruzeRoutes.HOME) {
                        navigateToHomeRoot()
                        return
                    }
                    if (currentRoute == route) return
                    navController.navigate(route) {
                        popUpTo(CruzeRoutes.HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                }

                LaunchedEffect(homeReturnTrigger) {
                    if (homeReturnTrigger > 0) {
                        navigateToHomeRoot()
                    }
                }

                val isHomeRoute = currentRoute == CruzeRoutes.HOME

                val lightHorizontalOverlay = remember(tokens.backgroundTop) {
                    Brush.horizontalGradient(
                        0.0f to tokens.backgroundTop.copy(alpha = 0.78f),
                        0.28f to tokens.backgroundTop.copy(alpha = 0.56f),
                        0.50f to tokens.backgroundTop.copy(alpha = 0.16f),
                        0.72f to tokens.backgroundTop.copy(alpha = 0.42f),
                        1.0f to tokens.backgroundTop.copy(alpha = 0.68f)
                    )
                }
                val lightVerticalOverlay = remember(tokens.backgroundTop, tokens.backgroundBottom) {
                    Brush.verticalGradient(
                        0.0f to tokens.backgroundTop.copy(alpha = 0.65f),
                        0.18f to Color.Transparent,
                        0.82f to Color.Transparent,
                        1.0f to tokens.backgroundBottom.copy(alpha = 0.55f)
                    )
                }
                val secondaryVerticalBrush = remember(tokens.backgroundTop, tokens.studioMid, tokens.backgroundBottom) {
                    Brush.verticalGradient(
                        0.0f to tokens.backgroundTop,
                        0.45f to tokens.studioMid,
                        0.78f to tokens.studioMid,
                        1.0f to tokens.backgroundBottom
                    )
                }
                val secondaryRadialBrush = remember(tokens.centerSpotlight, tokens.studioMid, tokens.isLightTheme) {
                    Brush.radialGradient(
                        colors = listOf(
                            tokens.centerSpotlight.copy(alpha = if (tokens.isLightTheme) 0.55f else 0.92f),
                            tokens.studioMid.copy(alpha = if (tokens.isLightTheme) 0.18f else 0.40f),
                            Color.Transparent
                        ),
                        radius = 1400f
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    // Renderiza apenas o fundo da rota atual evitando overdraw duplo e camadas offscreen de alpha
                    if (isHomeRoute) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            val isInspection = LocalInspectionMode.current
                            Crossfade(
                                targetState = settings.wallpaperVariant,
                                animationSpec = tween(durationMillis = 480),
                                label = "home_wallpaper_crossfade"
                            ) { variant ->
                                if (isInspection) {
                                    Image(
                                        painter = painterResource(id = HomeWallpaperCache.resourceIdFor(variant)),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    var wallpaperBitmap by remember(variant) {
                                        androidx.compose.runtime.mutableStateOf(
                                            viewModel.getCachedWallpaper(variant)
                                        )
                                    }
                                    LaunchedEffect(variant) {
                                        if (wallpaperBitmap == null) {
                                            wallpaperBitmap = viewModel.loadWallpaper(variant)
                                        }
                                    }
                                    val bmp = wallpaperBitmap
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(tokens.backgroundTop)
                                        )
                                    }
                                }
                            }
                            if (tokens.isLightTheme) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(lightHorizontalOverlay)
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(lightVerticalOverlay)
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(secondaryVerticalBrush)
                                .background(secondaryRadialBrush)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        TopStatusBarHost(viewModel = viewModel)

                        Box(modifier = Modifier.weight(1f)) {
                            // Transições instantâneas limpas: sem crossfade de 700ms nem elementos sobrepostos
                            NavHost(
                                navController = navController,
                                startDestination = CruzeRoutes.HOME,
                                enterTransition = { EnterTransition.None },
                                exitTransition = { ExitTransition.None },
                                popEnterTransition = { EnterTransition.None },
                                popExitTransition = { ExitTransition.None },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                composable(CruzeRoutes.HOME) {
                                    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
                                    val telemetry by viewModel.telemetrySnapshot.collectAsStateWithLifecycle()
                                    val fuelSummary by viewModel.fuelEconomySummary.collectAsStateWithLifecycle()
                                    val visibleAlerts by viewModel.visibleVehicleAlerts.collectAsStateWithLifecycle()
                                    HomeScreen(
                                        playerState = playerState,
                                        telemetry = telemetry,
                                        overallConsumptionKmPerL = fuelSummary.overallConsumptionKmPerL,
                                        settings = settings,
                                        getCachedAlbumArt = viewModel::getCachedAlbumArt,
                                        loadAlbumArt = viewModel::loadAlbumArt,
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onSeekTo = viewModel::seekTo,
                                        onPreviousTrack = viewModel::previousTrack,
                                        onNextTrack = viewModel::nextTrack,
                                        onCycleRepeat = viewModel::cycleRepeatMode,
                                        onOpenFullPlayer = { navController.navigate(CruzeRoutes.PLAYER) },
                                        onOpenLibrary = { navController.navigate(CruzeRoutes.LIBRARY) },
                                        onOpenTelemetry = { navigateRootTab(CruzeRoutes.TELEMETRY) },
                                        onOpenFuelHistory = { navigateRootTab(CruzeRoutes.TELEMETRY_FUEL) },
                                        onCycleWallpaper = viewModel::cycleWallpaper,
                                        visibleAlerts = visibleAlerts,
                                        onDismissAlert = viewModel::dismissVehicleAlert,
                                        onOpenAlertTarget = { target ->
                                            navigateRootTab(
                                                if (target == VehicleAlertTarget.FUEL) {
                                                    CruzeRoutes.TELEMETRY_FUEL
                                                } else {
                                                    CruzeRoutes.TELEMETRY
                                                }
                                            )
                                        }
                                    )
                                }

                                composable(CruzeRoutes.APPS) {
                                    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
                                    val sortOrder by viewModel.appSortOrder.collectAsStateWithLifecycle()
                                    val showHiddenApps by viewModel.showHiddenApps.collectAsStateWithLifecycle()
                                    AppsDrawerScreen(
                                        installedApps = apps,
                                        sortOrder = sortOrder,
                                        showHiddenApps = showHiddenApps,
                                        loadAppIconBitmap = viewModel::loadAppIconBitmap,
                                        onChangeSortOrder = viewModel::setAppSortOrder,
                                        onToggleShowHidden = viewModel::toggleShowHiddenApps,
                                        onRefreshApps = viewModel::refreshApps,
                                        onLaunchApp = viewModel::launchApp,
                                        onNavigateRoute = { route -> navigateRootTab(route) },
                                        onTogglePinned = viewModel::toggleAppPinned,
                                        onToggleHidden = viewModel::toggleAppHidden,
                                        onAssignShortcut = viewModel::saveShortcut
                                    )
                                }

                                composable(CruzeRoutes.TELEMETRY) {
                                    TelemetryRouteHost(
                                        viewModel = viewModel,
                                        settings = settings,
                                        initialCategory = TelemetryCategory.ALL,
                                        onOpenObdConfig = { navController.navigate(CruzeRoutes.OBD_CONFIG) },
                                        onOpenSettings = { navController.navigate(CruzeRoutes.SETTINGS) }
                                    )
                                }

                                composable(CruzeRoutes.TELEMETRY_FUEL) {
                                    TelemetryRouteHost(
                                        viewModel = viewModel,
                                        settings = settings,
                                        initialCategory = TelemetryCategory.FUEL,
                                        onOpenObdConfig = { navController.navigate(CruzeRoutes.OBD_CONFIG) },
                                        onOpenSettings = { navController.navigate(CruzeRoutes.SETTINGS) }
                                    )
                                }

                                composable(CruzeRoutes.OBD_CONFIG) {
                                    val obdDiagnostics by viewModel.obdDiagnostics.collectAsStateWithLifecycle()
                                    val telemetry by viewModel.telemetrySnapshot.collectAsStateWithLifecycle()
                                    ObdConfigScreen(
                                        diagnostics = obdDiagnostics,
                                        snapshot = telemetry,
                                        settings = settings,
                                        onBack = { navController.popBackStack() },
                                        onReconnectNow = viewModel::refreshTelemetry,
                                        onRefreshDiagnostics = viewModel::refreshObdDiagnostics,
                                        onRequestBluetoothPermission = {
                                            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                arrayOf(
                                                    Manifest.permission.BLUETOOTH_CONNECT,
                                                    Manifest.permission.BLUETOOTH_SCAN,
                                                    Manifest.permission.ACCESS_FINE_LOCATION
                                                )
                                            } else {
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            }
                                            telemetryPermissionsLauncher.launch(perms)
                                        },
                                        onSaveMac = viewModel::updateObdTargetMac,
                                        onToggleGpsFallback = { enabled ->
                                            viewModel.updateSettings { it.copy(useGpsSpeedFallback = enabled) }
                                        }
                                    )
                                }

                                composable(CruzeRoutes.PLAYER) {
                                    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
                                    FullPlayerScreen(
                                        playerState = playerState,
                                        settings = settings,
                                        getCachedAlbumArt = viewModel::getCachedAlbumArt,
                                        loadAlbumArt = viewModel::loadAlbumArt,
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onSeekTo = viewModel::seekTo,
                                        onPrevious = viewModel::previousTrack,
                                        onNext = viewModel::nextTrack,
                                        onCycleRepeat = viewModel::cycleRepeatMode,
                                        onOpenLibrary = { navController.navigate(CruzeRoutes.LIBRARY) },
                                        onOpenEqualizer = { navController.navigate(CruzeRoutes.EQUALIZER) },
                                        onDismissBanner = viewModel::clearPlayerBanner
                                    )
                                }

                                composable(CruzeRoutes.EQUALIZER) {
                                    val eqState by viewModel.equalizerState.collectAsStateWithLifecycle()
                                    EqualizerScreen(
                                        eqState = eqState,
                                        onBack = { navController.popBackStack() },
                                        onToggleEnabled = viewModel::setEqEnabled,
                                        onSelectPreset = viewModel::selectEqPreset,
                                        onBandLevelChanged = viewModel::setEqBandLevel,
                                        onBassBoostChanged = viewModel::setBassBoostStrength,
                                        onVirtualizerChanged = viewModel::setVirtualizerStrength,
                                        onLoudnessChanged = viewModel::setLoudnessGainMb,
                                        onBalanceChanged = viewModel::setAudioBalance,
                                        onResetFlat = viewModel::resetEqFlat
                                    )
                                }

                                composable(CruzeRoutes.LIBRARY) {
                                    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
                                    val scanState by viewModel.libraryScanState.collectAsStateWithLifecycle()
                                    val usbState by viewModel.usbState.collectAsStateWithLifecycle()
                                    val hasPermission by viewModel.hasStoragePermission.collectAsStateWithLifecycle()
                                    val initialPlayer = remember { viewModel.playerState.value.copy(positionMs = 0L) }
                                    val playerStateNoTick by remember(viewModel) {
                                        viewModel.playerState
                                            .map { it.copy(positionMs = 0L) }
                                            .distinctUntilChanged()
                                    }.collectAsStateWithLifecycle(initialValue = initialPlayer)
                                    val quarantined by viewModel.quarantinedFiles.collectAsStateWithLifecycle()
                                    MusicLibraryScreen(
                                        tracks = tracks,
                                        scanState = scanState,
                                        usbState = usbState,
                                        hasStoragePermission = hasPermission,
                                        hasUsbTreeConfigured = !settings.usbTreeUri.isNullOrBlank(),
                                        playerState = playerStateNoTick,
                                        showAlbumArt = settings.showAlbumArt,
                                        quarantineCount = quarantined.size,
                                        getCachedAlbumArt = viewModel::getCachedAlbumArt,
                                        loadAlbumArt = viewModel::loadAlbumArt,
                                        onRequestPermission = { audioPermissionLauncher.launch(audioPermission) },
                                        onSelectUsbFolder = { usbFolderLauncher.launch(null) },
                                        onRescanLibrary = viewModel::scanLibrary,
                                        onPlayTrack = { track, queue ->
                                            viewModel.playTrack(track, queue)
                                            navController.navigate(CruzeRoutes.PLAYER)
                                        },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onOpenPlayer = { navigateRootTab(CruzeRoutes.PLAYER) },
                                        onQuarantineTrack = { track -> viewModel.quarantineTrack(track) },
                                        onOpenQuarantine = { navController.navigate(CruzeRoutes.QUARANTINE) }
                                    )
                                }

                                composable(CruzeRoutes.QUARANTINE) {
                                    val quarantined by viewModel.quarantinedFiles.collectAsStateWithLifecycle()
                                    QuarantineScreen(
                                        files = quarantined,
                                        onBack = { navController.popBackStack() },
                                        onRestore = viewModel::restoreFromQuarantine,
                                        onDeletePermanently = viewModel::deleteFromQuarantine
                                    )
                                }

                                composable(CruzeRoutes.SETTINGS) {
                                    SettingsRouteHost(
                                        viewModel = viewModel,
                                        settings = settings,
                                        initialCategory = SettingsCategory.APPEARANCE,
                                        onOpenLibrary = { navController.navigate(CruzeRoutes.LIBRARY) },
                                        onOpenObdConfig = { navController.navigate(CruzeRoutes.OBD_CONFIG) }
                                    )
                                }

                                composable(CruzeRoutes.SETTINGS_SHORTCUTS) {
                                    SettingsRouteHost(
                                        viewModel = viewModel,
                                        settings = settings,
                                        initialCategory = SettingsCategory.SHORTCUTS,
                                        onOpenLibrary = { navController.navigate(CruzeRoutes.LIBRARY) },
                                        onOpenObdConfig = { navController.navigate(CruzeRoutes.OBD_CONFIG) }
                                    )
                                }

                                composable(CruzeRoutes.GPS_MAP) {
                                    val gpsState by viewModel.gpsNavigationState.collectAsStateWithLifecycle()
                                    val telemetry by viewModel.telemetrySnapshot.collectAsStateWithLifecycle()
                                    val usbState by viewModel.usbState.collectAsStateWithLifecycle()
                                    val offlineRegions by viewModel.offlineMapRegions.collectAsStateWithLifecycle()
                                    val downloadState by viewModel.offlineDownloadState.collectAsStateWithLifecycle()
                                    GpsMapScreen(
                                        gpsState = gpsState,
                                        telemetry = telemetry,
                                        settings = settings,
                                        usbState = usbState,
                                        offlineRegions = offlineRegions,
                                        downloadState = downloadState,
                                        offlineMapManager = viewModel.offlineMapManager,
                                        onEnterScreen = viewModel::onGpsMapEntered,
                                        onLeaveScreen = viewModel::onGpsMapExited,
                                        onRequestLocationPermission = {
                                            telemetryPermissionsLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        },
                                        onRequestUsbMapFolder = {
                                            mapUsbFolderLauncher.launch(null)
                                        },
                                        onToggleOfflineOnlyMode = { enabled ->
                                            viewModel.updateSettings { it.copy(mapOfflineOnlyMode = enabled) }
                                        },
                                        onStartOfflineDownload = viewModel::startOfflineMapDownload,
                                        onCancelOfflineDownload = viewModel::cancelOfflineMapDownload,
                                        onClearDownloadStatus = viewModel::clearOfflineDownloadStatus,
                                        onDeleteOfflineRegion = viewModel::deleteOfflineMapRegion
                                    )
                                }
                            }
                        }

                        BottomNavBar(
                            currentRoute = currentRoute,
                            shortcut1 = settings.shortcut1,
                            shortcut2 = settings.shortcut2,
                            shortcut3 = settings.shortcut3,
                            shortcut4 = settings.shortcut4,
                            onNavigateHome = { navigateToHomeRoot() },
                            onNavigateApps = { navigateRootTab(CruzeRoutes.APPS) },
                            onTriggerShortcut1 = {
                                viewModel.executeShortcut(settings.shortcut1.slot) { route ->
                                    navigateRootTab(route)
                                }
                            },
                            onTriggerShortcut2 = {
                                viewModel.executeShortcut(settings.shortcut2.slot) { route ->
                                    navigateRootTab(route)
                                }
                            },
                            onTriggerShortcut3 = {
                                viewModel.executeShortcut(settings.shortcut3.slot) { route ->
                                    navigateRootTab(route)
                                }
                            },
                            onTriggerShortcut4 = {
                                viewModel.executeShortcut(settings.shortcut4.slot) { route ->
                                    navigateRootTab(route)
                                }
                            }
                        )
                    }

                    UiFeedbackOverlay(
                        viewModel = viewModel,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )

                    if (tokens.dimAlpha > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = tokens.dimAlpha))
                        )
                    }
                }

                AudioControlModalHost(viewModel = viewModel)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_HOME -> {
                requestReturnToHome()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                viewModel.togglePlayPause()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (!viewModel.playerState.value.isPlaying) viewModel.togglePlayPause()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (viewModel.playerState.value.isPlaying) viewModel.togglePlayPause()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                viewModel.nextTrack()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                viewModel.previousTrack()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        configureImmersiveSystemBars()
        viewModel.onAppForegrounded()
    }

    override fun onStop() {
        viewModel.onAppBackgrounded()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            configureImmersiveSystemBars()
        }
    }

    private fun configureImmersiveSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    }
}

@Composable
private fun TopStatusBarHost(viewModel: MainViewModel) {
    val initialTemp = remember { viewModel.telemetrySnapshot.value.ambientAirTempCelsius }
    val ambientTemp by remember(viewModel) {
        viewModel.telemetrySnapshot
            .map { it.ambientAirTempCelsius }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialTemp)
    val telemetry = remember(ambientTemp) {
        com.example.models.TelemetrySnapshot(ambientAirTempCelsius = ambientTemp)
    }
    TopStatusBar(telemetry = telemetry)
}

@Composable
private fun TelemetryRouteHost(
    viewModel: MainViewModel,
    settings: LauncherSettings,
    initialCategory: TelemetryCategory,
    onOpenObdConfig: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val telemetry by viewModel.telemetrySnapshot.collectAsStateWithLifecycle()
    val fuelSummary by viewModel.fuelEconomySummary.collectAsStateWithLifecycle()
    val tripHistory by viewModel.tripHistory.collectAsStateWithLifecycle()
    TelemetryScreen(
        snapshot = telemetry,
        fuelSummary = fuelSummary,
        tripHistory = tripHistory,
        settings = settings,
        initialCategory = initialCategory,
        onRefreshSensor = viewModel::refreshTelemetry,
        onOpenObdConfig = onOpenObdConfig,
        onOpenTelemetrySettings = onOpenSettings,
        onSaveCurrentTrip = viewModel::saveCurrentTrip,
        onResetCurrentTrip = viewModel::resetCurrentTrip,
        onResetOverallConsumption = viewModel::resetOverallConsumption,
        onDeleteTrip = viewModel::deleteTripRecord
    )
}

@Composable
private fun SettingsRouteHost(
    viewModel: MainViewModel,
    settings: LauncherSettings,
    initialCategory: SettingsCategory,
    onOpenLibrary: () -> Unit,
    onOpenObdConfig: () -> Unit
) {
    val initialTelemetryHealth = remember(viewModel) {
        val snap = viewModel.telemetrySnapshot.value
        com.example.models.TelemetrySnapshot(
            healthState = snap.healthState,
            diagnosticMessage = snap.diagnosticMessage
        )
    }
    val telemetry by remember(viewModel) {
        viewModel.telemetrySnapshot
            .map {
                com.example.models.TelemetrySnapshot(
                    healthState = it.healthState,
                    diagnosticMessage = it.diagnosticMessage
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialTelemetryHealth)
    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
    val logs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val updateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    SettingsScreen(
        settings = settings,
        telemetrySnapshot = telemetry,
        installedApps = apps,
        diagnosticLogs = logs,
        recoveryCount = viewModel.getRecoveryCount(),
        initialCategory = initialCategory,
        onUpdateSettings = viewModel::updateSettings,
        onSaveShortcut = viewModel::saveShortcut,
        onOpenLibrary = onOpenLibrary,
        onOpenObdConfig = onOpenObdConfig,
        onExportLogsText = viewModel::exportLogsText,
        onClearLogs = viewModel::clearLogs,
        onResetSettings = viewModel::resetSettings,
        onRestoreDismissedAlerts = viewModel::restoreDismissedVehicleAlerts,
        currentAppVersionName = viewModel.currentAppVersionName,
        currentAppVersionCode = viewModel.currentAppVersionCode,
        appUpdateState = updateState,
        onCheckForAppUpdate = viewModel::checkForAppUpdate,
        onDownloadAndInstallUpdate = viewModel::downloadAndInstallUpdate,
        onInstallPendingUpdate = viewModel::installPendingUpdate,
        onOpenInstallPermissionSettings = viewModel::openInstallPermissionSettings,
        onCancelAppUpdateDownload = viewModel::cancelAppUpdateDownload,
        onDismissAppUpdateState = viewModel::dismissAppUpdateState
    )
}

@Composable
private fun UiFeedbackOverlay(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val uiFeedback by viewModel.uiFeedback.collectAsStateWithLifecycle()

    LaunchedEffect(uiFeedback) {
        if (uiFeedback != null) {
            delay(3200L)
            viewModel.clearFeedback()
        }
    }

    uiFeedback?.let { msg ->
        Box(
            modifier = modifier
                .padding(top = 62.dp)
                .background(tokens.surfaceElevated, RoundedCornerShape(10.dp))
                .border(1.dp, tokens.accent, RoundedCornerShape(10.dp))
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.textPrimary
            )
        }
    }
}

@Composable
private fun AudioControlModalHost(viewModel: MainViewModel) {
    val showAudioModal by viewModel.showAudioControlModal.collectAsStateWithLifecycle()
    if (!showAudioModal) return
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    AudioControlDialog(
        volume = playerState.volumeLevel,
        isMuted = playerState.isMuted,
        onSetVolume = viewModel::setVolume,
        onToggleMute = viewModel::toggleMute,
        onDismiss = viewModel::dismissAudioControlModal
    )
}

@Composable
private fun AudioControlDialog(
    volume: Float,
    isMuted: Boolean,
    onSetVolume: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalCruzeTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surfaceElevated,
        title = { Text("Controle de Áudio", color = tokens.textPrimary) },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(onClick = onToggleMute) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Mudo",
                        tint = if (isMuted) tokens.warning else tokens.accentBright
                    )
                }
                Slider(
                    value = if (isMuted) 0f else volume,
                    onValueChange = onSetVolume,
                    colors = SliderDefaults.colors(
                        thumbColor = tokens.accentBright,
                        activeTrackColor = tokens.accent,
                        inactiveTrackColor = tokens.border
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isMuted) "MUDO" else "${(volume * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textPrimary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = tokens.accentBright)
            }
        }
    )
}

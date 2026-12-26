package com.example.gps

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.models.LauncherSettings
import com.example.models.SpeedDataOrigin
import com.example.models.SpeedUnit
import com.example.models.TelemetrySnapshot
import com.example.music.UsbVolumeState
import com.example.theme.LocalCruzeTokens
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.modules.OfflineTileProvider
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Centro inicial do Brasil enquanto ainda não existe fix GPS nem região salva
private val DEFAULT_FALLBACK_POINT = GeoPoint(-23.55052, -46.63331)

@SuppressLint("ClickableViewAccessibility")
@Composable
fun GpsMapScreen(
    gpsState: GpsNavigationState,
    telemetry: TelemetrySnapshot,
    settings: LauncherSettings,
    usbState: UsbVolumeState,
    offlineRegions: List<OfflineMapRegion>,
    downloadState: OfflineDownloadState,
    offlineMapManager: OfflineMapManager,
    onEnterScreen: () -> Unit,
    onLeaveScreen: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestUsbMapFolder: () -> Unit,
    onToggleOfflineOnlyMode: (Boolean) -> Unit,
    onStartOfflineDownload: (String, MapBoundingBox, OfflineMapStorageTarget) -> Unit,
    onCancelOfflineDownload: () -> Unit,
    onClearDownloadStatus: () -> Unit,
    onDeleteOfflineRegion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current

    var followVehicle by remember { mutableStateOf(true) }
    var headingUp by remember { mutableStateOf(true) }
    var is3dMode by remember { mutableStateOf(true) }
    var autoZoomEnabled by remember { mutableStateOf(true) }
    var currentDynamicZoom by remember { mutableDoubleStateOf(GpsNavigationMath.ZOOM_URBAN) }
    var lastAutoZoomApplyMs by remember { mutableLongStateOf(0L) }
    var showOfflineDialog by remember { mutableStateOf(false) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var vehicleMarkerRef by remember { mutableStateOf<Marker?>(null) }
    var visibleBoxForDownload by remember { mutableStateOf<MapBoundingBox?>(null) }
    var hasCenteredOnce by remember { mutableStateOf(false) }

    val darkMapFilter = remember { buildDarkMapColorFilter() }
    val arrowDrawable = remember(tokens.accentBright, density) {
        BitmapDrawable(context.resources, createVehicleArrowBitmap(tokens.accentBright.toArgb(), density))
    }

    val visibleRegions = remember(offlineRegions, usbState) {
        offlineMapManager.filterVisibleRegions(offlineRegions, usbState)
    }

    val offlineArchiveFiles = remember(offlineRegions, usbState) {
        offlineMapManager.getExistingArchiveFiles(usbState)
    }

    val storageDestinations = remember(usbState, settings.mapUsbTreeUri, showOfflineDialog) {
        offlineMapManager.getStorageDestinations(usbState, settings.mapUsbTreeUri)
    }

    // Ativa rastreamento GPS apenas enquanto esta tela está aberta e limpa ao sair
    DisposableEffect(lifecycleOwner) {
        onEnterScreen()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    onEnterScreen()
                    mapViewRef?.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    mapViewRef?.onPause()
                    onLeaveScreen()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onLeaveScreen()
            mapViewRef?.onPause()
            mapViewRef?.onDetach()
            mapViewRef = null
            vehicleMarkerRef = null
        }
    }

    // Seleciona fonte de velocidade real: prioriza OBD-II quando conectado, senão GPS
    val displaySpeedKmh = when {
        telemetry.speedOrigin == SpeedDataOrigin.OBD2 && telemetry.speedKmh != null -> telemetry.speedKmh
        gpsState.speedKmh != null -> gpsState.speedKmh
        telemetry.speedKmh != null -> telemetry.speedKmh
        else -> null
    }
    val speedSourceLabel = when {
        telemetry.speedOrigin == SpeedDataOrigin.OBD2 && telemetry.speedKmh != null -> "OBD"
        gpsState.speedKmh != null -> "GPS"
        telemetry.speedKmh != null -> "OBD"
        else -> "GPS"
    }
    val speedValueText = displaySpeedKmh?.let { kmh ->
        val value = if (settings.speedUnit == SpeedUnit.KMH) kmh else kmh * 0.621371f
        value.roundToInt().toString()
    } ?: "--"

    val bearing = gpsState.bearingDegrees
    val cardinal = GpsNavigationMath.cardinalLabel(bearing)
    val degreesText = bearing?.let { "${it.roundToInt()}°" } ?: "--°"

    val targetTilt = GpsNavigationMath.computeDrivingTiltDegrees(
        speedKmh = displaySpeedKmh,
        is3dMode = is3dMode,
        headingUp = headingUp,
        followVehicle = followVehicle
    )
    val animatedTilt by animateFloatAsState(
        targetValue = targetTilt,
        animationSpec = tween(durationMillis = 450),
        label = "gps_3d_tilt"
    )
    val horizonAlpha by animateFloatAsState(
        targetValue = if (animatedTilt > 1f) 1f else 0f,
        animationSpec = tween(durationMillis = 350),
        label = "gps_horizon_alpha"
    )

    // Atualiza modo online / Somente Offline e reage quando o pendrive USB é conectado/removido
    LaunchedEffect(settings.mapOfflineOnlyMode, offlineArchiveFiles, mapViewRef) {
        val map = mapViewRef ?: return@LaunchedEffect
        configureMapTileProvider(
            mapView = map,
            offlineOnly = settings.mapOfflineOnlyMode,
            archiveFiles = offlineArchiveFiles
        )
    }

    // Atualiza filtro escuro/claro de acordo com o tema da launcher
    LaunchedEffect(tokens.isLightTheme, mapViewRef) {
        val map = mapViewRef ?: return@LaunchedEffect
        map.overlayManager.tilesOverlay.setColorFilter(if (tokens.isLightTheme) null else darkMapFilter)
        map.invalidate()
    }

    // Mantém offset de visão de direção (veículo no terço inferior com ~72% de pista à frente)
    LaunchedEffect(headingUp, followVehicle, mapViewRef) {
        val map = mapViewRef ?: return@LaunchedEffect
        applyDrivingViewOffset(map, active = headingUp && followVehicle)
        map.invalidate()
    }

    // Atualiza posição, orientação de direção e zoom dinâmico por velocidade
    LaunchedEffect(
        gpsState.latitude,
        gpsState.longitude,
        gpsState.bearingDegrees,
        displaySpeedKmh,
        followVehicle,
        headingUp,
        autoZoomEnabled,
        mapViewRef
    ) {
        val map = mapViewRef ?: return@LaunchedEffect
        val lat = gpsState.latitude
        val lon = gpsState.longitude
        if (lat != null && lon != null) {
            val point = GeoPoint(lat, lon)
            val marker = vehicleMarkerRef ?: Marker(map).also { created ->
                created.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                created.setFlat(false)
                created.icon = arrowDrawable
                created.setInfoWindow(null)
                map.overlays.add(created)
                vehicleMarkerRef = created
            }
            if (marker.icon !== arrowDrawable) {
                marker.icon = arrowDrawable
            }
            marker.position = point
            marker.rotation = if (headingUp) 0f else -(gpsState.bearingDegrees ?: 0f)

            val shouldDriveOffset = headingUp && followVehicle
            applyDrivingViewOffset(map, shouldDriveOffset)

            val targetZoom = if (autoZoomEnabled && shouldDriveOffset) {
                val candidate = GpsNavigationMath.computeDynamicZoom(displaySpeedKmh, currentDynamicZoom)
                val now = System.currentTimeMillis()
                if (!hasCenteredOnce || (abs(candidate - currentDynamicZoom) > 0.05 && now - lastAutoZoomApplyMs >= 1500L)) {
                    currentDynamicZoom = candidate
                    lastAutoZoomApplyMs = now
                    candidate
                } else {
                    null
                }
            } else {
                null
            }

            if (!hasCenteredOnce) {
                hasCenteredOnce = true
                map.controller.setZoom(targetZoom ?: GpsNavigationMath.ZOOM_URBAN)
                map.controller.setCenter(point)
            } else if (followVehicle) {
                if (targetZoom != null) {
                    map.controller.animateTo(point, targetZoom, 450L)
                } else {
                    map.controller.animateTo(point)
                }
            }

            map.mapOrientation = if (headingUp && gpsState.bearingDegrees != null) {
                -gpsState.bearingDegrees
            } else {
                0f
            }
            map.invalidate()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("gps_map_screen")
    ) {
        if (!gpsState.hasPermission) {
            GpsPermissionPrompt(
                onRequestPermission = onRequestLocationPermission,
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .background(tokens.backgroundTop)
            ) {
                val viewportHeightPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
                val cameraDistUnits = (viewportHeightPx * 1.9f / (72f * density)).coerceIn(8f, 32f)

                AndroidView(
                    factory = { ctx ->
                        offlineMapManager.configureOsmdroid()
                        MapView(ctx).apply {
                            setTileSource(TileSourceFactory.MAPNIK)
                            isTilesScaledToDpi = true
                            setMultiTouchControls(true)
                            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                            minZoomLevel = 4.0
                            maxZoomLevel = 19.0
                            controller.setZoom(15.5)
                            val initialPoint = visibleRegions.firstOrNull()?.let { r ->
                                GeoPoint(
                                    (r.bounds.north + r.bounds.south) / 2.0,
                                    (r.bounds.east + r.bounds.west) / 2.0
                                )
                            } ?: DEFAULT_FALLBACK_POINT
                            controller.setCenter(initialPoint)
                            overlayManager.tilesOverlay.setColorFilter(if (tokens.isLightTheme) null else darkMapFilter)

                            addOnLayoutChangeListener(
                                View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                                    applyDrivingViewOffset(this, active = headingUp && followVehicle)
                                }
                            )

                            setOnTouchListener { _, event ->
                                if (event.action == MotionEvent.ACTION_MOVE) {
                                    if (followVehicle || autoZoomEnabled) {
                                        followVehicle = false
                                        autoZoomEnabled = false
                                        applyDrivingViewOffset(this, active = false)
                                    }
                                }
                                false
                            }
                            configureMapTileProvider(this, settings.mapOfflineOnlyMode, offlineArchiveFiles)
                            onResume()
                            mapViewRef = this
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .requiredSize(maxWidth * 1.50f, maxHeight * 1.45f)
                        .graphicsLayer {
                            rotationX = animatedTilt
                            cameraDistance = cameraDistUnits
                            transformOrigin = TransformOrigin(0.5f, 0.652f)
                        }
                )

                // Degradê atmosférico no horizonte para suavizar a borda superior do mapa inclinado em 3D
                if (horizonAlpha > 0.01f) {
                    val tiltRatio = (animatedTilt / GpsNavigationMath.TILT_3D_MAX_DEGREES).coerceIn(0f, 1f)
                    val skyEnd = (0.04f + tiltRatio * 0.25f).coerceIn(0.05f, 0.31f)
                    val fadeEnd = (skyEnd + 0.14f).coerceAtMost(0.48f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = horizonAlpha }
                            .background(
                                Brush.verticalGradient(
                                    0.0f to tokens.backgroundTop,
                                    skyEnd to tokens.backgroundTop.copy(alpha = 0.96f),
                                    fadeEnd to Color.Transparent
                                )
                            )
                    )
                }
            }

            // Canto superior esquerdo: Bússola compacta
            CompassHudPill(
                bearingDegrees = bearing,
                cardinal = cardinal,
                degreesText = degreesText,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
            )

            // Aviso discreto caso GPS esteja desativado no dispositivo
            if (!gpsState.providerEnabled) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.surfaceElevated.copy(alpha = 0.94f))
                        .border(1.dp, tokens.warning.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("gps_disabled_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GpsOff,
                        contentDescription = null,
                        tint = tokens.warning,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.gps_disabled_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.textPrimary
                    )
                }
            }

            // Canto superior direito: Status de sinal + Mapas offline + Controles do mapa
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SignalStatusPill(
                        gpsState = gpsState,
                        offlineOnlyMode = settings.mapOfflineOnlyMode,
                        savedRegionCount = visibleRegions.size
                    )

                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (downloadState is OfflineDownloadState.Downloading) {
                                    tokens.accentGlow
                                } else {
                                    tokens.surfaceElevated.copy(alpha = 0.92f)
                                }
                            )
                            .border(
                                1.dp,
                                if (downloadState is OfflineDownloadState.Downloading) tokens.accent else tokens.border,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                val map = mapViewRef
                                if (map != null) {
                                    val bb = map.boundingBox
                                    visibleBoxForDownload = MapBoundingBox(
                                        north = bb.latNorth,
                                        south = bb.latSouth,
                                        east = bb.lonEast,
                                        west = bb.lonWest
                                    )
                                }
                                showOfflineDialog = true
                            }
                            .padding(horizontal = 14.dp)
                            .testTag("gps_offline_maps_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (settings.mapOfflineOnlyMode) Icons.Rounded.CloudDone else Icons.Rounded.CloudDownload,
                            contentDescription = stringResource(R.string.gps_offline_maps),
                            tint = tokens.accentBright,
                            modifier = Modifier.size(20.dp)
                        )
                        val btnText = if (downloadState is OfflineDownloadState.Downloading) {
                            "${(downloadState.progressFraction * 100).roundToInt()}%"
                        } else {
                            stringResource(R.string.gps_offline_maps)
                        }
                        Text(
                            text = btnText,
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = tokens.textPrimary
                        )
                    }
                }

                // Controles verticais táteis (>= 48.dp)
                MapIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.gps_zoom_in),
                    onClick = {
                        autoZoomEnabled = false
                        mapViewRef?.controller?.zoomIn()
                    },
                    testTag = "gps_zoom_in_button"
                )
                MapIconButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = stringResource(R.string.gps_zoom_out),
                    onClick = {
                        autoZoomEnabled = false
                        mapViewRef?.controller?.zoomOut()
                    },
                    testTag = "gps_zoom_out_button"
                )
                MapIconButton(
                    icon = Icons.Rounded.MyLocation,
                    contentDescription = stringResource(R.string.gps_center_car),
                    active = followVehicle,
                    onClick = {
                        followVehicle = true
                        autoZoomEnabled = true
                        val map = mapViewRef
                        val lat = gpsState.latitude
                        val lon = gpsState.longitude
                        if (map != null && lat != null && lon != null) {
                            val targetZoom = GpsNavigationMath.computeDynamicZoom(displaySpeedKmh, currentDynamicZoom)
                            currentDynamicZoom = targetZoom
                            lastAutoZoomApplyMs = System.currentTimeMillis()
                            applyDrivingViewOffset(map, active = headingUp)
                            map.controller.animateTo(GeoPoint(lat, lon), targetZoom, 450L)
                        }
                    },
                    testTag = "gps_center_button"
                )
                MapIconButton(
                    icon = if (headingUp) Icons.Rounded.Navigation else Icons.Rounded.Explore,
                    contentDescription = stringResource(
                        if (headingUp) R.string.gps_orientation_heading else R.string.gps_orientation_north
                    ),
                    active = headingUp,
                    onClick = {
                        headingUp = !headingUp
                        val map = mapViewRef
                        if (map != null) {
                            applyDrivingViewOffset(map, active = headingUp && followVehicle)
                            map.mapOrientation = if (headingUp && gpsState.bearingDegrees != null) {
                                -gpsState.bearingDegrees
                            } else {
                                0f
                            }
                            map.invalidate()
                        }
                    },
                    testTag = "gps_orientation_button"
                )
                MapLabelButton(
                    label = if (is3dMode) "3D" else "2D",
                    contentDescription = stringResource(
                        if (is3dMode) R.string.gps_3d_mode_off else R.string.gps_3d_mode_on
                    ),
                    active = is3dMode && headingUp && followVehicle,
                    onClick = {
                        val enabling3d = !is3dMode
                        is3dMode = enabling3d
                        if (enabling3d) {
                            headingUp = true
                            followVehicle = true
                            autoZoomEnabled = true
                            val map = mapViewRef
                            if (map != null) {
                                applyDrivingViewOffset(map, active = true)
                                val lat = gpsState.latitude
                                val lon = gpsState.longitude
                                if (lat != null && lon != null) {
                                    val targetZoom = GpsNavigationMath.computeDynamicZoom(displaySpeedKmh, currentDynamicZoom)
                                    currentDynamicZoom = targetZoom
                                    lastAutoZoomApplyMs = System.currentTimeMillis()
                                    map.controller.animateTo(GeoPoint(lat, lon), targetZoom, 450L)
                                }
                                map.mapOrientation = gpsState.bearingDegrees?.let { -it } ?: 0f
                                map.invalidate()
                            }
                        }
                    },
                    testTag = "gps_3d_toggle_button"
                )
            }

            // Canto inferior esquerdo: Velocímetro digital grande tabular
            SpeedHudCard(
                speedText = speedValueText,
                unitLabel = settings.speedUnit.suffix,
                sourceLabel = speedSourceLabel,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
            )
        }
    }

    if (showOfflineDialog) {
        OfflineMapsDialog(
            visibleBox = visibleBoxForDownload,
            visibleRegions = visibleRegions,
            storageDestinations = storageDestinations,
            downloadState = downloadState,
            offlineOnlyMode = settings.mapOfflineOnlyMode,
            suggestedName = remember(showOfflineDialog) { offlineMapManager.suggestRegionName() },
            onRequestUsbMapFolder = onRequestUsbMapFolder,
            onToggleOfflineOnly = onToggleOfflineOnlyMode,
            onDownloadVisibleArea = { name, box, target ->
                onStartOfflineDownload(name, box, target)
            },
            onCancelDownload = onCancelOfflineDownload,
            onClearStatus = onClearDownloadStatus,
            onViewRegion = { region ->
                showOfflineDialog = false
                followVehicle = false
                autoZoomEnabled = false
                mapViewRef?.let { map ->
                    applyDrivingViewOffset(map, active = false)
                    map.zoomToBoundingBox(
                        BoundingBox(
                            region.bounds.north,
                            region.bounds.east,
                            region.bounds.south,
                            region.bounds.west
                        ),
                        true,
                        32
                    )
                }
            },
            onDeleteRegion = onDeleteOfflineRegion,
            onDismiss = { showOfflineDialog = false }
        )
    }
}

@Composable
private fun CompassHudPill(
    bearingDegrees: Float?,
    cardinal: String,
    degreesText: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.surfaceElevated.copy(alpha = 0.92f))
            .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("gps_compass_hud"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tokens.accentGlow),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Navigation,
                contentDescription = "Bússola $cardinal $degreesText",
                tint = tokens.accentBright,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(bearingDegrees ?: 0f)
            )
        }
        Column {
            Text(
                text = cardinal,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                ),
                color = tokens.textPrimary
            )
            Text(
                text = degreesText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum",
                    fontSize = 12.sp
                ),
                color = tokens.textSecondary
            )
        }
    }
}

@Composable
private fun SpeedHudCard(
    speedText: String,
    unitLabel: String,
    sourceLabel: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = modifier
            .widthIn(min = 126.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.surfaceElevated.copy(alpha = 0.92f))
            .border(1.dp, tokens.border, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag("gps_speed_hud"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = speedText,
            style = MaterialTheme.typography.displayMedium.copy(
                fontSize = 46.sp,
                lineHeight = 48.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = tokens.textPrimary,
            maxLines = 1
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = unitLabel,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.textSecondary
            )
            Text(
                text = "• $sourceLabel",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.accentBright
            )
        }
    }
}

@Composable
private fun SignalStatusPill(
    gpsState: GpsNavigationState,
    offlineOnlyMode: Boolean,
    savedRegionCount: Int
) {
    val tokens = LocalCruzeTokens.current
    val (icon, text, color) = when {
        offlineOnlyMode -> Triple(
            Icons.Rounded.CloudOff,
            if (savedRegionCount > 0) "Somente offline" else "Offline sem mapas",
            if (savedRegionCount > 0) tokens.accentBright else tokens.warning
        )
        !gpsState.isNetworkAvailable -> Triple(
            Icons.Rounded.CloudOff,
            "Sem internet (cache)",
            tokens.warning
        )
        gpsState.hasFix -> Triple(
            Icons.Rounded.GpsFixed,
            gpsState.accuracyMeters?.let { "GPS ±${it.roundToInt()} m" } ?: "GPS ativo",
            tokens.accentBright
        )
        else -> Triple(
            Icons.Rounded.GpsNotFixed,
            "Buscando sinal…",
            tokens.textSecondary
        )
    }
    Row(
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.surfaceElevated.copy(alpha = 0.92f))
            .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp)
            .testTag("gps_signal_pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = tokens.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun MapIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    testTag: String
) {
    val tokens = LocalCruzeTokens.current
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) tokens.accentGlow else tokens.surfaceElevated.copy(alpha = 0.92f))
            .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) tokens.accentBright else tokens.textPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun MapLabelButton(
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean,
    testTag: String
) {
    val tokens = LocalCruzeTokens.current
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) tokens.accentGlow else tokens.surfaceElevated.copy(alpha = 0.92f))
            .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            ),
            color = if (active) tokens.accentBright else tokens.textPrimary
        )
    }
}

@Composable
private fun GpsPermissionPrompt(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.surfaceElevated)
            .border(1.dp, tokens.border, RoundedCornerShape(16.dp))
            .padding(24.dp)
            .testTag("gps_permission_prompt"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Map,
            contentDescription = null,
            tint = tokens.accentBright,
            modifier = Modifier.size(42.dp)
        )
        Text(
            text = stringResource(R.string.gps_permission_title),
            style = MaterialTheme.typography.titleLarge,
            color = tokens.textPrimary
        )
        Text(
            text = stringResource(R.string.gps_permission_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary
        )
        Button(
            onClick = onRequestPermission,
            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
            modifier = Modifier
                .height(48.dp)
                .testTag("gps_permission_button")
        ) {
            Text(stringResource(R.string.gps_permission_button), color = tokens.backgroundTop)
        }
    }
}

@Composable
private fun OfflineMapsDialog(
    visibleBox: MapBoundingBox?,
    visibleRegions: List<OfflineMapRegion>,
    storageDestinations: List<StorageDestinationInfo>,
    downloadState: OfflineDownloadState,
    offlineOnlyMode: Boolean,
    suggestedName: String,
    onRequestUsbMapFolder: () -> Unit,
    onToggleOfflineOnly: (Boolean) -> Unit,
    onDownloadVisibleArea: (String, MapBoundingBox, OfflineMapStorageTarget) -> Unit,
    onCancelDownload: () -> Unit,
    onClearStatus: () -> Unit,
    onViewRegion: (OfflineMapRegion) -> Unit,
    onDeleteRegion: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalCruzeTokens.current
    var regionName by remember(suggestedName) { mutableStateOf(suggestedName) }
    var selectedTarget by remember { mutableStateOf(OfflineMapStorageTarget.INTERNAL) }

    val internalDest = storageDestinations.firstOrNull { it.target == OfflineMapStorageTarget.INTERNAL }
    val usbDest = storageDestinations.firstOrNull { it.target == OfflineMapStorageTarget.USB }
    val usbConnected = usbDest != null && (usbDest.available || usbDest.needsSafAuthorization)

    LaunchedEffect(usbConnected) {
        if (!usbConnected && selectedTarget == OfflineMapStorageTarget.USB) {
            selectedTarget = OfflineMapStorageTarget.INTERNAL
        }
    }

    val estimate = remember(visibleBox) {
        visibleBox?.let {
            GpsNavigationMath.estimateOfflineTiles(
                it,
                GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MIN,
                GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MAX
            )
        }
    }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surfaceElevated,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Mapas Offline", color = tokens.textPrimary)
                val totalUsed = visibleRegions.sumOf { it.sizeBytes }
                Text(
                    text = GpsNavigationMath.formatBytesMb(totalUsed),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = tokens.accentBright
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("offline_maps_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Modo Somente Offline
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tokens.surface)
                        .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                        .clickable { onToggleOfflineOnly(!offlineOnlyMode) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Modo somente offline", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                        Text("Usa apenas mapas salvos sem dados móveis", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                    }
                    Switch(
                        checked = offlineOnlyMode,
                        onCheckedChange = onToggleOfflineOnly,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = tokens.backgroundTop,
                            checkedTrackColor = tokens.accentBright
                        ),
                        modifier = Modifier.testTag("offline_only_switch")
                    )
                }

                // Seção de download da área visível atual
                when (downloadState) {
                    is OfflineDownloadState.Downloading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(tokens.surface)
                                .border(1.dp, tokens.accent, RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Baixando em ${downloadState.target.label}: ${downloadState.regionName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = tokens.textPrimary
                            )
                            LinearProgressIndicator(
                                progress = { downloadState.progressFraction },
                                color = tokens.accentBright,
                                trackColor = tokens.border,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${downloadState.completedTiles}/${downloadState.totalTiles} tiles • zoom ${downloadState.currentZoom}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = tokens.textSecondary
                                )
                                TextButton(
                                    onClick = onCancelDownload,
                                    modifier = Modifier.testTag("offline_cancel_download_button")
                                ) {
                                    Text("Cancelar", color = tokens.error)
                                }
                            }
                        }
                    }

                    else -> {
                        if (downloadState is OfflineDownloadState.Completed) {
                            Text(
                                text = "Salvo (${downloadState.region.storageTarget.label}): ${downloadState.region.name} (${GpsNavigationMath.formatBytesMb(downloadState.region.sizeBytes)})",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.accentBright
                            )
                        } else if (downloadState is OfflineDownloadState.Failed) {
                            Text(
                                text = downloadState.message,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.error
                            )
                        }

                        if (estimate != null && !offlineOnlyMode) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tokens.surface)
                                    .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = regionName,
                                    onValueChange = { regionName = it.take(40) },
                                    label = { Text("Nome da região") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("offline_region_name_input")
                                )

                                Text(
                                    text = "Onde salvar",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tokens.textSecondary
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    StorageTargetCard(
                                        title = "Interna",
                                        subtitle = GpsNavigationMath.formatFreeSpace(internalDest?.freeBytes ?: 0L),
                                        icon = Icons.Rounded.Memory,
                                        selected = selectedTarget == OfflineMapStorageTarget.INTERNAL,
                                        enabled = true,
                                        onClick = { selectedTarget = OfflineMapStorageTarget.INTERNAL },
                                        testTag = "offline_target_internal",
                                        modifier = Modifier.weight(1f)
                                    )
                                    val usbSubtitle = when {
                                        usbDest == null || (!usbDest.available && !usbDest.needsSafAuthorization) -> "Sem pendrive"
                                        usbDest.needsSafAuthorization -> "Autorizar pasta"
                                        else -> GpsNavigationMath.formatFreeSpace(usbDest.freeBytes)
                                    }
                                    StorageTargetCard(
                                        title = "Pendrive USB",
                                        subtitle = usbSubtitle,
                                        icon = Icons.Rounded.Usb,
                                        selected = selectedTarget == OfflineMapStorageTarget.USB,
                                        enabled = usbConnected,
                                        onClick = { selectedTarget = OfflineMapStorageTarget.USB },
                                        testTag = "offline_target_usb",
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                val needsSafForSelection = selectedTarget == OfflineMapStorageTarget.USB &&
                                    usbDest?.needsSafAuthorization == true

                                if (needsSafForSelection) {
                                    OutlinedButton(
                                        onClick = onRequestUsbMapFolder,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("offline_usb_authorize_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderOpen,
                                            contentDescription = null,
                                            tint = tokens.accentBright,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Autorizar pasta no pendrive", color = tokens.textPrimary)
                                    }
                                }

                                Text(
                                    text = "Área visível • Equilibrado (zoom 10–15) • ${estimate.totalTiles} tiles (~${GpsNavigationMath.formatBytesMb(estimate.estimatedBytes)})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (estimate.exceedsSafeLimit) tokens.warning else tokens.textSecondary
                                )
                                if (estimate.exceedsSafeLimit) {
                                    Text(
                                        text = "Área grande demais (máx. ${GpsNavigationMath.MAX_OFFLINE_TILES} tiles). Aproxime o zoom no mapa.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.warning
                                    )
                                }
                                Button(
                                    onClick = {
                                        onClearStatus()
                                        visibleBox?.let { onDownloadVisibleArea(regionName, it, selectedTarget) }
                                    },
                                    enabled = !estimate.exceedsSafeLimit && visibleBox != null && !needsSafForSelection,
                                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("offline_download_start_button")
                                ) {
                                    Text("Baixar área visível", color = tokens.backgroundTop)
                                }
                            }
                        } else if (offlineOnlyMode) {
                            Text(
                                text = "Desative \"Modo somente offline\" para baixar novas áreas.",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.textSecondary
                            )
                        }
                    }
                }

                // Lista de regiões salvas (somente acessíveis no momento: interna + USB conectado)
                Text(
                    text = "Regiões salvas (${visibleRegions.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.textPrimary
                )
                if (visibleRegions.isEmpty()) {
                    Text(
                        text = "Nenhuma região baixada ainda. Enquadre sua cidade no mapa e toque em \"Baixar área visível\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        visibleRegions.forEach { region ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tokens.surface)
                                    .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = region.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        val isUsb = region.storageTarget == OfflineMapStorageTarget.USB
                                        Text(
                                            text = if (isUsb) "USB" else "Interna",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (isUsb) tokens.accentBright else tokens.textSecondary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isUsb) tokens.accentGlow else tokens.surfaceElevated)
                                                .border(
                                                    1.dp,
                                                    if (isUsb) tokens.accent.copy(alpha = 0.6f) else tokens.border,
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "${GpsNavigationMath.formatBytesMb(region.sizeBytes)} • z${region.zoomMin}–${region.zoomMax} • ${dateFormat.format(Date(region.createdAtMs))}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = tokens.textSecondary
                                    )
                                }
                                IconButton(
                                    onClick = { onViewRegion(region) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Visibility,
                                        contentDescription = "Ver região no mapa",
                                        tint = tokens.accentBright,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteRegion(region.id) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("offline_delete_${region.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Excluir região offline",
                                        tint = tokens.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Fechar", color = tokens.textPrimary)
            }
        }
    )
}

@Composable
private fun StorageTargetCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    Row(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    selected -> tokens.accentGlow
                    else -> tokens.surfaceElevated
                }
            )
            .border(
                1.dp,
                when {
                    selected -> tokens.accent
                    else -> tokens.border
                },
                RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                !enabled -> tokens.textSecondary.copy(alpha = 0.45f)
                selected -> tokens.accentBright
                else -> tokens.textPrimary
            },
            modifier = Modifier.size(18.dp)
        )
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) tokens.textPrimary else tokens.textSecondary.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = if (enabled) tokens.textSecondary else tokens.textSecondary.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun applyDrivingViewOffset(mapView: MapView, active: Boolean) {
    // Como o MapView tem overscan de 1.45x na altura, 0.152f mantém o veículo em ~72% da tela visível
    // e perfeitamente alinhado ao TransformOrigin(0.5f, 0.652f) da câmera 3D.
    val targetOffsetY = if (active && mapView.height > 0) {
        (mapView.height * 0.152f).roundToInt()
    } else {
        0
    }
    mapView.setMapCenterOffset(0, targetOffsetY)
}

private fun configureMapTileProvider(
    mapView: MapView,
    offlineOnly: Boolean,
    archiveFiles: List<File>
) {
    val context = mapView.context
    if (offlineOnly && archiveFiles.isNotEmpty()) {
        runCatching {
            mapView.setUseDataConnection(false)
            val provider = OfflineTileProvider(
                SimpleRegisterReceiver(context),
                archiveFiles.toTypedArray()
            )
            mapView.tileProvider = provider
            mapView.tileProvider.clearTileCache()
        }
    } else if (offlineOnly) {
        // Pendrive desconectado ou sem mapas internos: remove provider antigo para não exibir handles inválidos
        if (mapView.tileProvider is OfflineTileProvider) {
            runCatching {
                mapView.tileProvider = MapTileProviderBasic(context, TileSourceFactory.MAPNIK)
                mapView.tileProvider.clearTileCache()
            }
        }
        mapView.setUseDataConnection(false)
    } else {
        if (mapView.tileProvider is OfflineTileProvider) {
            runCatching {
                mapView.tileProvider = MapTileProviderBasic(context, TileSourceFactory.MAPNIK)
            }
        }
        mapView.setUseDataConnection(true)
    }
    mapView.invalidate()
}

private fun buildDarkMapColorFilter(): ColorMatrixColorFilter {
    // Inversão suave com leve tom azul-petróleo para conforto noturno automotivo
    val inverse = floatArrayOf(
        -0.88f, 0f, 0f, 0f, 232f,
        0f, -0.84f, 0f, 0f, 238f,
        0f, 0f, -0.76f, 0f, 245f,
        0f, 0f, 0f, 1f, 0f
    )
    return ColorMatrixColorFilter(ColorMatrix(inverse))
}

private fun createVehicleArrowBitmap(fillColor: Int, density: Float): Bitmap {
    val size = (44f * density).roundToInt().coerceIn(64, 160)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = size / 2f
    val cy = size / 2f

    // Halo translúcido para destacar a posição do veículo em qualquer zoom ou tema
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = android.graphics.Color.argb(
            62,
            android.graphics.Color.red(fillColor),
            android.graphics.Color.green(fillColor),
            android.graphics.Color.blue(fillColor)
        )
    }
    canvas.drawCircle(cx, cy, size * 0.44f, haloPaint)

    val marginTop = size * 0.12f
    val marginSide = size * 0.21f
    val marginBottom = size * 0.16f
    val notchY = size * 0.67f

    val path = Path().apply {
        moveTo(cx, marginTop)
        lineTo(size - marginSide, size - marginBottom)
        lineTo(cx, notchY)
        lineTo(marginSide, size - marginBottom)
        close()
    }

    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (size * 0.095f).coerceAtLeast(5f)
        strokeJoin = Paint.Join.ROUND
        color = android.graphics.Color.argb(120, 0, 0, 0)
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (size * 0.055f).coerceAtLeast(3f)
        strokeJoin = Paint.Join.ROUND
        color = android.graphics.Color.WHITE
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    canvas.drawPath(path, shadowPaint)
    canvas.drawPath(path, fillPaint)
    canvas.drawPath(path, strokePaint)
    return bitmap
}

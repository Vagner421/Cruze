package com.example.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.AudioTrack
import com.example.models.ConsumptionUnit
import com.example.models.LauncherSettings
import com.example.models.PlayerState
import com.example.models.RepeatMode
import com.example.models.TelemetrySnapshot
import com.example.telemetry.VehicleAlertTarget
import com.example.telemetry.VehicleAlertType
import com.example.telemetry.VehicleHealthAlert
import com.example.theme.LocalCruzeTokens
import com.example.ui.components.AlbumArtView
import com.example.ui.components.CircularSpeedGauge
import com.example.ui.components.HomeAlertBanner
import com.example.ui.components.formatDurationMs
import java.util.Locale

@Composable
fun HomeScreen(
    playerState: PlayerState,
    telemetry: TelemetrySnapshot,
    overallConsumptionKmPerL: Float?,
    settings: LauncherSettings,
    loadAlbumArt: suspend (AudioTrack) -> Bitmap?,
    getCachedAlbumArt: (AudioTrack) -> Bitmap? = { null },
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenTelemetry: () -> Unit,
    onOpenFuelHistory: () -> Unit,
    onCycleWallpaper: () -> Unit = {},
    visibleAlerts: List<VehicleHealthAlert> = emptyList(),
    onDismissAlert: (VehicleAlertType) -> Unit = {},
    onOpenAlertTarget: (VehicleAlertTarget) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .testTag("home_screen")
    ) {
        val compactHeight = maxHeight < 360.dp
        val gaugeSize = when {
            maxHeight < 320.dp -> 158.dp
            maxHeight < 410.dp -> 196.dp
            else -> 236.dp
        }
        val cardArtSize = when {
            maxHeight < 320.dp -> 66.dp
            maxHeight < 410.dp -> 82.dp
            else -> 100.dp
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // COLUNA ESQUERDA: Velocímetro circular + Temperatura do motor & Consumo médio alinhados verticalmente ao widget
            Column(
                modifier = Modifier
                    .weight(0.28f)
                    .wrapContentHeight()
                    .clickable(onClick = onOpenTelemetry)
                    .testTag("home_telemetry_panel"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 12.dp)
            ) {
                CircularSpeedGauge(
                    speedKmh = telemetry.speedKmh,
                    speedUnit = settings.speedUnit,
                    speedOrigin = telemetry.speedOrigin,
                    valueFontSize = if (compactHeight) 38.sp else 52.sp,
                    modifier = Modifier.size(gaugeSize)
                )

                // Rodapé da coluna esquerda: Temperatura do motor | Consumo médio (com traços vazios "--" se desconectado)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Thermostat,
                            contentDescription = stringResource(R.string.telemetry_temp_label),
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val tempValue = telemetry.coolantTempCelsius?.toString() ?: "--"
                        val tempColor = when {
                            telemetry.coolantTempCelsius == null -> tokens.textSecondary
                            telemetry.coolantTempCelsius >= 115 -> tokens.error
                            telemetry.coolantTempCelsius >= 110 -> tokens.warning
                            else -> tokens.textPrimary
                        }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = tempValue,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = if (compactHeight) 18.sp else 22.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = tempColor,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "°C",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                color = tokens.textSecondary,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "TEMPERATURA\nDO MOTOR",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                letterSpacing = 0.6.sp
                            ),
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }

                    VerticalDivider(
                        modifier = Modifier.height(66.dp),
                        thickness = 1.dp,
                        color = tokens.divider
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onOpenFuelHistory)
                            .testTag("home_overall_consumption_touch"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocalGasStation,
                            contentDescription = stringResource(R.string.telemetry_consumption_label),
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val consumptionText = overallConsumptionKmPerL?.let { kml ->
                            if (settings.consumptionUnit == ConsumptionUnit.KM_PER_L) {
                                String.format(Locale.US, "%.1f", kml)
                            } else {
                                val l100 = if (kml > 0.1f) 100f / kml else 0f
                                String.format(Locale.US, "%.1f", l100)
                            }
                        } ?: "--"
                        val consumptionColor = if (overallConsumptionKmPerL != null) {
                            tokens.textPrimary
                        } else {
                            tokens.textSecondary
                        }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = consumptionText,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = if (compactHeight) 18.sp else 22.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = consumptionColor,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (settings.consumptionUnit == ConsumptionUnit.KM_PER_L) "km/L" else settings.consumptionUnit.suffix,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = tokens.textSecondary,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "CONSUMO\nGERAL",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                letterSpacing = 0.6.sp
                            ),
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                }
            }

            // COLUNA CENTRAL: Toque curto abre Telemetria; segurar o dedo alterna o wallpaper com feedback háptico
            val openTelemetryDesc = stringResource(R.string.cd_open_telemetry)
            val switchWallpaperDesc = stringResource(R.string.cd_switch_wallpaper)
            val haptic = LocalHapticFeedback.current
            @OptIn(ExperimentalFoundationApi::class)
            Box(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
                    .semantics {
                        contentDescription = "$openTelemetryDesc. $switchWallpaperDesc"
                    }
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = openTelemetryDesc,
                        onLongClickLabel = switchWallpaperDesc,
                        onClick = onOpenTelemetry,
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCycleWallpaper()
                        }
                    )
                    .testTag("home_center_car_touch")
            )

            // COLUNA DIREITA: Widget compacto e translúcido do Player de Música (sem ondas dinâmicas)
            FloatingHomePlayerCard(
                playerState = playerState,
                settings = settings,
                artSize = cardArtSize,
                compactHeight = compactHeight,
                loadAlbumArt = loadAlbumArt,
                getCachedAlbumArt = getCachedAlbumArt,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onPreviousTrack = onPreviousTrack,
                onNextTrack = onNextTrack,
                onCycleRepeat = onCycleRepeat,
                onOpenFullPlayer = onOpenFullPlayer,
                onOpenLibrary = onOpenLibrary,
                modifier = Modifier
                    .weight(0.27f)
                    .wrapContentHeight()
            )
        }

        if (visibleAlerts.isNotEmpty()) {
            HomeAlertBanner(
                alerts = visibleAlerts,
                onDismiss = onDismissAlert,
                onOpenTarget = onOpenAlertTarget,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp)
            )
        }
    }
}

@Composable
private fun FloatingHomePlayerCard(
    playerState: PlayerState,
    settings: LauncherSettings,
    artSize: androidx.compose.ui.unit.Dp,
    compactHeight: Boolean,
    loadAlbumArt: suspend (AudioTrack) -> Bitmap?,
    getCachedAlbumArt: (AudioTrack) -> Bitmap? = { null },
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalCruzeTokens.current
    val currentTrack = playerState.currentTrack

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Transparent)
            .padding(horizontal = 14.dp, vertical = if (compactHeight) 10.dp else 14.dp)
            .testTag("home_player_card"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compactHeight) 7.dp else 9.dp)
    ) {
        if (currentTrack == null) {
            // Visual compacto sem bordas e 100% transparente sobre o papel de parede
            Box(
                modifier = Modifier
                    .size(artSize)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Transparent)
                    .clickable(onClick = onOpenLibrary)
                    .testTag("home_empty_library_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.LibraryMusic,
                    contentDescription = stringResource(R.string.cd_open_library),
                    tint = tokens.accentBright,
                    modifier = Modifier.size(34.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenLibrary)
                    .testTag("home_open_library_button"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Sem reprodução",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (compactHeight) 17.sp else 19.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Toque para abrir pastas USB",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = 0f,
                    onValueChange = {},
                    enabled = false,
                    colors = SliderDefaults.colors(
                        disabledThumbColor = tokens.textMuted,
                        disabledActiveTrackColor = tokens.border,
                        disabledInactiveTrackColor = tokens.border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "--:--",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = tokens.textMuted
                    )
                    Text(
                        text = "--:--",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = tokens.textMuted
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPreviousTrack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.cd_previous_track), tint = tokens.textMuted, modifier = Modifier.size(30.dp))
                }
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(tokens.playDiscSurface.copy(alpha = 0.88f))
                        .clickable(onClick = onOpenLibrary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = tokens.playDiscContent,
                        modifier = Modifier.size(31.dp)
                    )
                }
                IconButton(onClick = onNextTrack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.cd_next_track), tint = tokens.textMuted, modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = onCycleRepeat, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Repeat, contentDescription = stringResource(R.string.cd_repeat), tint = tokens.textMuted, modifier = Modifier.size(24.dp))
                }
            }
        } else {
            AlbumArtView(
                track = currentTrack,
                showAlbumArt = settings.showAlbumArt,
                loadBitmap = loadAlbumArt,
                getCachedBitmap = getCachedAlbumArt,
                modifier = Modifier
                    .size(artSize)
                    .clickable(onClick = onOpenFullPlayer)
                    .testTag("home_album_art")
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenFullPlayer)
                    .testTag("home_track_info"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = currentTrack.title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (compactHeight) 17.sp else 20.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = currentTrack.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                val duration = playerState.durationMs.coerceAtLeast(1L)
                val progress = (playerState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

                Slider(
                    value = progress,
                    onValueChange = { frac -> onSeekTo((frac * duration).toLong()) },
                    colors = SliderDefaults.colors(
                        thumbColor = tokens.textPrimary,
                        activeTrackColor = tokens.textPrimary.copy(alpha = 0.85f),
                        inactiveTrackColor = tokens.border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .testTag("home_progress_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatDurationMs(playerState.positionMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = tokens.textSecondary
                    )
                    Text(
                        text = formatDurationMs(playerState.durationMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = tokens.textSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onPreviousTrack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("home_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_previous_track),
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(tokens.playDiscSurface)
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("home_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_pause),
                        tint = tokens.playDiscContent,
                        modifier = Modifier.size(31.dp)
                    )
                }

                IconButton(
                    onClick = onNextTrack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("home_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_track),
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(
                    onClick = onCycleRepeat,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("home_repeat_button")
                ) {
                    Icon(
                        imageVector = if (playerState.repeatMode == RepeatMode.ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        },
                        contentDescription = stringResource(R.string.cd_repeat),
                        tint = if (playerState.repeatMode != RepeatMode.OFF) tokens.accentBright else tokens.textSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
